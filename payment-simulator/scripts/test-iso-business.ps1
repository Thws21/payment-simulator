param([string]$ReportPath='docs/iso-business-validation-2026-10-30.json',[switch]$Quick)
$ErrorActionPreference='Stop'
$project=Split-Path $PSScriptRoot -Parent
$compose=Join-Path $project 'infra/iso-business-acceptance.compose.yaml'
$base='http://127.0.0.1:18082/api/v1'
$results=[Collections.Generic.List[object]]::new()
$previousScenario=$env:ISO_SCENARIO;$previousCode=$env:ISO_RESPONSE_CODE
function Check($ok,$message){if(-not $ok){throw $message}}
function Api($method,$path,$body=$null,$key=''){
 $h=@{Authorization="Bearer $script:token"};if($key){$h['Idempotency-Key']=$key}
 $p=@{Uri="$base$path";Method=$method;Headers=$h;ContentType='application/json'};if($null -ne $body){$p.Body=$body|ConvertTo-Json -Depth 15 -Compress};Invoke-RestMethod @p
}
function Db($sql){$r=$sql|docker compose -f $compose exec -T db psql -X -At -v ON_ERROR_STOP=1 -U acq -d acq_simulator;if($LASTEXITCODE -ne 0){throw 'SQL kiểm chứng thất bại'};($r -join "`n").Trim()}
function Scenario($name,$code='00'){
 $env:ISO_SCENARIO=$name;$env:ISO_RESPONSE_CODE=$code
 docker compose -f $compose up -d --force-recreate mock | Out-Host
 if($LASTEXITCODE -ne 0){throw 'Không khởi động được Go'}
 $ready=$false
 for($i=0;$i -lt 240;$i++){$log=docker compose -f $compose logs --no-color mock 2>&1|Out-String;if($log -match 'Persistent connection accepted'){$ready=$true;break};Start-Sleep -Milliseconds 250}
 Check $ready 'Chưa có kết nối ACQ–Go'
}
function Submit($type){
 $terminal=if($type -eq 'CASH'){'40000000-0000-0000-0000-000000000012'}else{'40000000-0000-0000-0000-000000000101'}
 $card=Api POST '/card-inputs' @{environment='MOCK';transactionType=$type;terminalId=$terminal;captureMode='MAGSTRIPE_FIXTURE';sourceProfileId='20000000-0000-0000-0000-000000000101';pinMode='NO_PIN'}
 $body=@{environment='MOCK';transactionType=$type;terminalId=$terminal;cardInputId=$card.cardInputId;currency='VND'}
 if($type -ne 'BALANCE_INQUIRY'){$body.amountMinor='150000'}
 $key=[guid]::NewGuid().ToString();$r=Api POST '/executions' $body $key;$same=Api POST '/executions' $body $key
 Check ($r.executionId -eq $same.executionId) 'Idempotency tạo execution khác'
 $r.executionId
}
function Wait($id,$status='RESPONSE_RECEIVED'){
 $deadline=[DateTime]::UtcNow.AddSeconds(15)
 do{$d=Api GET "/executions/$id";if($d.deliveryStatus -eq $status){return $d};if($d.deliveryStatus -eq 'FAILED_NOT_SENT'){throw "Chuẩn bị/gửi thất bại: $id"};Start-Sleep -Milliseconds 100}while([DateTime]::UtcNow -lt $deadline)
 throw "Không đạt trạng thái $status cho $id ($($d.deliveryStatus))"
}
function Record($d,$scenario){
 $wire=Db "SELECT correlation_data->'verification'->>'key' FROM transaction_executions WHERE id='$($d.executionId)'"
 $log=docker compose -f $compose logs --no-color mock 2>&1|Out-String
 $stan=($wire -split '\|')[2];$rx=[regex]::Matches($log,'RX MTI="(?:0200|0420)" STAN="'+$stan+'"').Count
 Check ($rx -eq 1) "Go nhận $rx lần cho $($d.executionId)"
 Check ((Db "SELECT count(*) FROM send_attempts WHERE execution_id='$($d.executionId)'") -eq '1') 'Không đúng một send attempt'
 $results.Add([pscustomobject]@{scenario=$scenario;executionId=$d.executionId;type=$d.transactionType;deliveryStatus=$d.deliveryStatus;businessOutcome=$d.businessOutcome;reversalOutcome=$d.reversalOutcome;cashOutcome=$d.cashOutcome;balanceDataStatus=$d.balanceDataStatus;goRxCount=$rx;passed=$true})
 $results|ConvertTo-Json -Depth 8|Set-Content (Join-Path $project $ReportPath)
}
try{
 $ready=$false
 for($i=0;$i -lt 120;$i++){try{Invoke-RestMethod 'http://127.0.0.1:18082/'|Out-Null;$ready=$true;break}catch{Start-Sleep -Milliseconds 500}}
 Check $ready 'Backend chưa sẵn sàng'
 $script:token=(Invoke-RestMethod "$base/auth/login" -Method Post -ContentType 'application/json' -Body '{"username":"tester","password":"AcceptanceOnly123!"}').accessToken
 Scenario normal
 foreach($type in @('RETAIL','CASH','BALANCE_INQUIRY')){
  $d=Wait (Submit $type);Check ($d.businessOutcome -eq 'APPROVED') 'Không approved'
  if($type -eq 'CASH'){Check ($d.cashOutcome -eq 'NOT_ATTEMPTED') 'Tự trả tiền';$cash=$d;Api POST "/executions/$($d.executionId)/cash-outcome" @{cashOutcome='NOT_DISPENSED'}|Out-Null}
  if($type -eq 'BALANCE_INQUIRY'){Check ($d.balanceDataStatus -eq 'VALID' -and @($d.balanceObservations).Count -eq 2) 'Sai số dư';Check ((Db "SELECT amount_minor IS NULL FROM transaction_executions WHERE id='$($d.executionId)'") -eq 't') 'Balance amount DB không NULL'}
  Record $d "normal-$type"
 }
 $key=[guid]::NewGuid().ToString();$body=@{reversalReason='CASH_NOT_DISPENSED'}
 $r=Api POST "/executions/$($cash.executionId)/reversals" $body $key;$same=Api POST "/executions/$($cash.executionId)/reversals" $body $key
 Check ($same.executionId -eq $r.executionId) 'Reversal replay sai';$d=Wait $r.executionId;Check ($d.reversalOutcome -eq 'ACKNOWLEDGED') 'Không ACK';Record $d 'normal-reversal'
 Check ((Api GET "/executions/$($cash.executionId)").businessOutcome -eq 'APPROVED') 'Ghi đè gốc'
 if(-not $Quick){
  $reversalOriginals=@{}
  foreach($name in @('05','68','91','silent','late','wrong-correlation','duplicate','conflict','malformed','disconnect','reorder','restart')){
   $original=Wait (Submit 'RETAIL');$reversalOriginals[$name]=$original.executionId;Record $original "setup-reversal-$name"
  }
  foreach($scenario in @('balance-zero','balance-negative','balance-malformed','balance-overflow','balance-missing','balance-currency')){
   Scenario $scenario;$d=Wait (Submit 'BALANCE_INQUIRY');Check ($d.businessOutcome -eq 'APPROVED') 'DE54 làm mất approved'
   $expected=if($scenario -in @('balance-zero','balance-negative')){'VALID'}elseif($scenario -eq 'balance-overflow'){'OVERFLOW'}else{'INVALID'}
   Check ($d.balanceDataStatus -eq $expected) "Sai chất lượng DE54 $scenario : $($d.balanceDataStatus)";Record $d $scenario
  }
  foreach($code in @('05','68','91')){Scenario normal $code;foreach($type in @('RETAIL','CASH','BALANCE_INQUIRY')){$d=Wait (Submit $type);Check ($d.businessOutcome -eq $(if($code -eq '05'){'DECLINED'}else{'UNKNOWN'})) 'Sai mapping response';Check (-not $d.actions.recordCashOutcome.allowed) 'Cho phép trả tiền sai';Record $d "$code-$type"};
   $r=Api POST "/executions/$($reversalOriginals[$code])/reversals" @{reversalReason='USER_REQUEST'} ([guid]::NewGuid().ToString());$d=Wait $r.executionId;Check ($d.reversalOutcome -eq $(if($code -eq '05'){'REJECTED'}else{'UNKNOWN'})) 'Sai mapping Reversal';Record $d "$code-REVERSAL"
  }
  foreach($scenario in @('silent','late','wrong-correlation','duplicate','conflict','malformed','disconnect','reorder')){
   Scenario $scenario
   if($scenario -in @('malformed','disconnect')){
    foreach($type in @('RETAIL','CASH','BALANCE_INQUIRY','REVERSAL')){
     Scenario $scenario
     if($type -eq 'REVERSAL'){$r=Api POST "/executions/$($reversalOriginals[$scenario])/reversals" @{reversalReason='USER_REQUEST'} ([guid]::NewGuid().ToString());$id=$r.executionId}else{$id=Submit $type}
     $d=Wait $id SENT_UNKNOWN;Check (-not $d.actions.recordCashOutcome.allowed) 'Lỗi socket mở trả tiền';Record $d "$scenario-$type"
    }
    continue
   }
   $ids=@();foreach($type in @('RETAIL','CASH','BALANCE_INQUIRY')){$ids+=Submit $type}
   $r=Api POST "/executions/$($reversalOriginals[$scenario])/reversals" @{reversalReason='USER_REQUEST'} ([guid]::NewGuid().ToString());$ids+=$r.executionId
   foreach($id in $ids){$status=if($scenario -in @('silent','wrong-correlation')){'TIMED_OUT'}elseif($scenario -in @('malformed','disconnect')){'SENT_UNKNOWN'}else{'RESPONSE_RECEIVED'};$d=Wait $id $status
    if($scenario -eq 'conflict'){for($j=0;$j -lt 20 -and $d.reviewStatus -ne 'REQUIRED';$j++){Start-Sleep -Milliseconds 100;$d=Api GET "/executions/$id"};Check ($d.reviewStatus -eq 'REQUIRED') 'Không đánh dấu conflict'}
    if($scenario -in @('silent','late','wrong-correlation','conflict','malformed','disconnect')){Check (-not $d.actions.recordCashOutcome.allowed) 'Cho trả tiền ở lỗi/late'}
    Record $d "$scenario-$($d.transactionType)"
   }
  }
  Scenario silent
  $id=Submit CASH;$d=Wait $id TIMED_OUT
  $r=Api POST "/executions/$($reversalOriginals['restart'])/reversals" @{reversalReason='USER_REQUEST'} ([guid]::NewGuid().ToString());$rev=Wait $r.executionId TIMED_OUT
  docker compose -f $compose restart backend | Out-Host
  $ready=$false
  for($j=0;$j -lt 480;$j++){try{$d=Api GET "/executions/$id";$ready=$true;break}catch{Start-Sleep -Milliseconds 250}}
  Check $ready 'Backend chưa sẵn sàng sau restart'
  Check ($d.deliveryStatus -eq 'TIMED_OUT') 'Restart làm mất timeout';Record $d 'restart-no-resend'
  $rev=Api GET "/executions/$($r.executionId)";Check ($rev.deliveryStatus -eq 'TIMED_OUT') 'Restart phát lại Reversal';Record $rev 'restart-reversal-no-resend'
 }
 $results|ConvertTo-Json -Depth 8|Set-Content (Join-Path $project $ReportPath)
 Write-Host "PASSED $($results.Count) scenarios"
}finally{ $env:ISO_SCENARIO='normal';$env:ISO_RESPONSE_CODE='00';docker compose -f $compose up -d --force-recreate mock|Out-Host;$env:ISO_SCENARIO=$previousScenario;$env:ISO_RESPONSE_CODE=$previousCode }
