param([switch]$SeparateEnvironment)
$ErrorActionPreference='Stop'
$project=Split-Path $PSScriptRoot -Parent
$port=if($SeparateEnvironment){18082}else{18081}
$compose=Join-Path $project $(if($SeparateEnvironment){'infra/iso-business-acceptance.compose.yaml'}else{'infra/retail-acceptance.compose.yaml'})
docker compose -f $compose up -d --build
if($LASTEXITCODE -ne 0){throw 'Không khởi động được môi trường'}
$ready=$false
for($i=0;$i -lt 120;$i++){
 try{Invoke-RestMethod "http://127.0.0.1:$port/" | Out-Null;$ready=$true;break}catch{Start-Sleep -Milliseconds 500}
}
if(-not $ready){throw 'Backend chưa sẵn sàng; xem compose logs backend'}
# Binding selection is performed at backend startup after Flyway.

$goReady=$false
for($i=0;$i -lt 240;$i++){
 $log=docker compose -f $compose logs --no-color mock 2>&1|Out-String
 if($log -match 'Persistent connection accepted'){$goReady=$true;break}
 Start-Sleep -Milliseconds 250
}
if(-not $goReady){throw 'Chưa có kết nối ACQ–Go; xem compose logs mock/backend'}
Write-Host "ISO lab sẵn sàng: http://127.0.0.1:$port"
