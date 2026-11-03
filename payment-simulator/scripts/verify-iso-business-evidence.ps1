param([string]$ReportPath='docs/iso-business-db-validation-2026-10-30.json')
$ErrorActionPreference='Stop'
$project=Split-Path $PSScriptRoot -Parent
$compose=Join-Path $project 'infra/iso-business-acceptance.compose.yaml'
function Db($sql){$r=$sql|docker compose -f $compose exec -T db psql -X -At -v ON_ERROR_STOP=1 -U acq -d acq_simulator;if($LASTEXITCODE -ne 0){throw 'SQL kiểm chứng thất bại'};($r -join "`n").Trim()}
$report=@(Get-Content (Join-Path $project 'docs/iso-business-validation-2026-10-30.json') -Raw|ConvertFrom-Json)
$ids=@($report.executionId)+@('cf690bfe-6f04-4b3b-a89c-32d78d018911','89c3f617-ed00-475a-ad6c-d6289ea8603a','176b4f51-36b2-478d-96d9-29dce25b25b9','bc81e112-c07c-4858-80fc-48b64f513275')
# Chỉ nội suy UUID của báo cáo nghiệm thu, không nhận SQL từ người dùng.
foreach($id in $ids){$null=[guid]::Parse($id)}
$filter=($ids|ForEach-Object{"'$_'"}) -join ','
$sql=@"
SELECT json_build_object(
 'schemaVersion',(SELECT max(version::int) FROM flyway_schema_history WHERE success),
 'executionsChecked',(SELECT count(*) FROM transaction_executions WHERE id IN ($filter)),
 'attemptMismatch',(SELECT count(*) FROM transaction_executions e WHERE e.id IN ($filter) AND (SELECT count(*) FROM send_attempts a WHERE a.execution_id=e.id)<>1),
 'balanceAmountMismatch',(SELECT count(*) FROM transaction_executions WHERE id IN ($filter) AND transaction_type='BALANCE_INQUIRY' AND amount_minor IS NOT NULL),
 'reversalOriginalMismatch',(SELECT count(*) FROM transaction_executions r JOIN transaction_executions o ON o.id=r.original_execution_id WHERE r.id IN ($filter) AND (r.connection_version_id<>o.connection_version_id OR r.terminal_id<>o.terminal_id OR r.amount_minor IS DISTINCT FROM o.amount_minor OR r.source_profile_id IS DISTINCT FROM o.source_profile_id OR r.card_input_id IS NOT NULL)),
 'de90Mismatch',(SELECT count(*) FROM transaction_executions r JOIN transaction_executions o ON o.id=r.original_execution_id WHERE r.id IN ($filter) AND r.correlation_data->'trace'->'fields'->>'90' IS DISTINCT FROM ('0200'||(o.correlation_data->'verification'->'echo'->>'11')||(o.correlation_data->'verification'->'echo'->>'7')||lpad(o.correlation_data->'verification'->'echo'->>'32',11,'0')||'00000000000')),
 'balancesOnUnapproved',(SELECT count(*) FROM balance_observations b JOIN transaction_executions e ON e.id=b.execution_id WHERE e.id IN ($filter) AND e.business_outcome<>'APPROVED'),
 'duplicateBalanceTypes',(SELECT count(*) FROM (SELECT b.execution_id,b.balance_type FROM balance_observations b WHERE b.execution_id IN ($filter) GROUP BY b.execution_id,b.balance_type HAVING count(*)>1) x),
 'clearPanInSnapshot',(SELECT count(*) FROM transaction_executions WHERE id IN ($filter) AND request_snapshot::text ~ '999999[0-9]{10}'),
 'uiExecutions',(SELECT json_agg(json_build_object('id',e.id,'type',e.transaction_type,'businessOutcome',e.business_outcome,'reversalOutcome',e.reversal_outcome,'cashOutcome',e.cash_outcome,'correlationKey',e.correlation_data->'verification'->>'key')) FROM transaction_executions e WHERE e.id IN ('cf690bfe-6f04-4b3b-a89c-32d78d018911','89c3f617-ed00-475a-ad6c-d6289ea8603a','176b4f51-36b2-478d-96d9-29dce25b25b9','bc81e112-c07c-4858-80fc-48b64f513275'))
);
"@
$result=Db $sql|ConvertFrom-Json
foreach($key in @('attemptMismatch','balanceAmountMismatch','reversalOriginalMismatch','de90Mismatch','balancesOnUnapproved','duplicateBalanceTypes','clearPanInSnapshot')){if($result.$key -ne 0){throw "Sai bất biến $key"}}
$trace=Get-Content (Join-Path $project 'docs/evidence/2026-10-30-iso/go-ui-trace.log') -Raw
$connections=@()
foreach($execution in $result.uiExecutions){
 $stan=($execution.correlationKey -split '\|')[2]
 $matches=[regex]::Matches($trace,'\[conn=(\d+) profile=acq-iso-lab-v1\] RX MTI="(?:0200|0420)" STAN="'+$stan+'"')
 if($matches.Count -ne 1){throw "Không đúng một Go RX cho UI $($execution.id)"}
 $connections+=$matches[0].Groups[1].Value
}
if(@($connections|Select-Object -Unique).Count -ne 1){throw 'UI bốn nghiệp vụ không dùng chung socket'}
$result|Add-Member NoteProperty uiSharedGoConnection $connections[0]
$result|Add-Member NoteProperty apiRecords $report.Count
$result|ConvertTo-Json -Depth 8|Set-Content (Join-Path $project $ReportPath)
Write-Host "PASSED database and UI wire invariants; $($result.executionsChecked) executions"
