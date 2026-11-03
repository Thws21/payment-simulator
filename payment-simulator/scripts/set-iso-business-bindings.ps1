param([ValidateSet('ISO','MOCK_JSON')][string]$Target='ISO',[switch]$LocalConnection)
$ErrorActionPreference='Stop'
$compose=Join-Path (Split-Path $PSScriptRoot -Parent) 'infra/iso-business-acceptance.compose.yaml'
$version=if($LocalConnection){'60000000-0000-0000-0000-000000000012'}else{'60000000-0000-0000-0000-000000000013'}
$values=if($Target -eq 'ISO'){
 "('RETAIL','$version','70000000-0000-0000-0000-000000000012'),('CASH','$version','70000000-0000-0000-0000-000000000013'),('BALANCE_INQUIRY','$version','70000000-0000-0000-0000-000000000014')"
}else{
 "('RETAIL','60000000-0000-0000-0000-000000000001','70000000-0000-0000-0000-000000000001'),('CASH','60000000-0000-0000-0000-000000000009','70000000-0000-0000-0000-000000000009'),('BALANCE_INQUIRY','60000000-0000-0000-0000-000000000009','70000000-0000-0000-0000-000000000010')"
}
$sql=@"
BEGIN;
LOCK TABLE active_configuration_bindings IN SHARE ROW EXCLUSIVE MODE;
INSERT INTO admin_audit_events(actor_id,entity_type,action,redacted_changes)
SELECT '10000000-0000-0000-0000-000000000001','active_configuration_bindings','SWITCH_BUSINESS_PROFILE',jsonb_build_object('target','$Target','before',jsonb_agg(to_jsonb(b))) FROM active_configuration_bindings b WHERE environment='MOCK';
UPDATE active_configuration_bindings b SET connection_version_id=v.connection::uuid,message_template_version_id=v.template::uuid,updated_by='10000000-0000-0000-0000-000000000001',updated_at=now()
FROM (VALUES $values) AS v(type,connection,template) WHERE b.environment='MOCK' AND b.transaction_type=v.type;
COMMIT;
"@
$sql | docker compose -f $compose exec -T db psql -X -v ON_ERROR_STOP=1 -U acq -d acq_simulator
if($LASTEXITCODE -ne 0){throw 'Chuyển binding thất bại, transaction đã rollback'}
