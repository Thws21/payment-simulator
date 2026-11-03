$ErrorActionPreference='Stop'
$project=Split-Path $PSScriptRoot -Parent
foreach($port in @(18082,12347)){
 if(Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue){throw "Cổng $port đang sử dụng; kiểm tra môi trường đang chạy trước khi khởi động"}
}
docker compose -f (Join-Path $project 'infra/iso-business-acceptance.compose.yaml') up -d --build
if($LASTEXITCODE -ne 0){throw 'Không khởi động được môi trường'}
$ready=$false
for($i=0;$i -lt 120;$i++){
 try{Invoke-RestMethod 'http://127.0.0.1:18082/' | Out-Null;$ready=$true;break}catch{Start-Sleep -Milliseconds 500}
}
if(-not $ready){throw 'Backend chưa sẵn sàng; xem compose logs backend'}
& (Join-Path $PSScriptRoot 'set-iso-business-bindings.ps1')

$goReady=$false
for($i=0;$i -lt 240;$i++){
 $log=docker compose -f (Join-Path $project 'infra/iso-business-acceptance.compose.yaml') logs --no-color mock 2>&1|Out-String
 if($log -match 'Persistent connection accepted'){$goReady=$true;break}
 Start-Sleep -Milliseconds 250
}
if(-not $goReady){throw 'Chưa có kết nối ACQ–Go; xem compose logs mock/backend'}
Write-Host 'ISO lab sẵn sàng: http://127.0.0.1:18082'
