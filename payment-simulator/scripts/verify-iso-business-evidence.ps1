param([string]$ComposeFile='infra/retail-acceptance.compose.yaml')
$ErrorActionPreference='Stop'
$project=Split-Path $PSScriptRoot -Parent
$compose=Join-Path $project $ComposeFile
# Read-only invariants for all executions created with the unified TCP lab.
$sql=@"
SELECT json_build_object(
 'executionsChecked',count(*),
 'attemptMismatch',count(*) FILTER (WHERE
   (SELECT count(*) FROM send_attempts a WHERE a.execution_id=e.id)>1 OR
   (e.delivery_status IN ('RESPONSE_RECEIVED','TIMED_OUT','SENT_UNKNOWN') AND
    (SELECT count(*) FROM send_attempts a WHERE a.execution_id=e.id)<>1)),
 'balanceAmountMismatch',count(*) FILTER (WHERE transaction_type='BALANCE_INQUIRY' AND amount_minor IS NOT NULL),
 'reversalOriginalMismatch',count(*) FILTER (WHERE transaction_type='REVERSAL' AND NOT EXISTS (
   SELECT 1 FROM transaction_executions o WHERE o.id=e.original_execution_id
   AND o.connection_version_id=e.connection_version_id AND o.terminal_id=e.terminal_id
   AND o.amount_minor IS NOT DISTINCT FROM e.amount_minor AND o.source_profile_id IS NOT DISTINCT FROM e.source_profile_id)
   OR transaction_type='REVERSAL' AND card_input_id IS NOT NULL),
 'de90Mismatch',count(*) FILTER (WHERE transaction_type='REVERSAL' AND
   correlation_data->'trace'->'fields'->>'90' IS DISTINCT FROM (
    SELECT '0200'||(o.correlation_data->'verification'->'echo'->>'11')||
     (o.correlation_data->'verification'->'echo'->>'7')||
     lpad(o.correlation_data->'verification'->'echo'->>'32',11,'0')||'00000000000'
    FROM transaction_executions o WHERE o.id=e.original_execution_id)),
 'clearPanInSnapshot',count(*) FILTER (WHERE request_snapshot::text ~ '999999[0-9]{10}'),
 'duplicateBalanceTypes',(SELECT count(*) FROM (
   SELECT b.execution_id,b.balance_type FROM balance_observations b
   JOIN transaction_executions x ON x.id=b.execution_id
   WHERE x.connection_version_id IN ('60000000-0000-0000-0000-000000000012','60000000-0000-0000-0000-000000000013')
   GROUP BY b.execution_id,b.balance_type HAVING count(*)>1) duplicates),
 'balancesOnUnapproved',(SELECT count(*) FROM balance_observations b JOIN transaction_executions x ON x.id=b.execution_id WHERE x.business_outcome<>'APPROVED' AND x.connection_version_id IN ('60000000-0000-0000-0000-000000000012','60000000-0000-0000-0000-000000000013'))
)
FROM transaction_executions e
WHERE e.connection_version_id IN ('60000000-0000-0000-0000-000000000012','60000000-0000-0000-0000-000000000013');
"@
$raw=$sql|docker compose -f $compose exec -T db psql -X -At -v ON_ERROR_STOP=1 -U acq -d acq_simulator
if($LASTEXITCODE -ne 0){throw 'SQL kiểm chứng thất bại'}
$result=($raw -join "`n")|ConvertFrom-Json
$result|ConvertTo-Json
if($result.executionsChecked -lt 1){throw 'Không có TCP execution để kiểm chứng; hãy chạy test-iso-business.ps1 trước'}
foreach($name in @('attemptMismatch','balanceAmountMismatch','reversalOriginalMismatch','de90Mismatch','clearPanInSnapshot','duplicateBalanceTypes','balancesOnUnapproved')){
 if($result.$name -ne 0){throw "Không đạt invariant $name"}
}
Write-Host "PASSED database invariants; $($result.executionsChecked) TCP executions checked"
