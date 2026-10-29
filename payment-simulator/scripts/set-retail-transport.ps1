param(
    [Parameter(Mandatory=$true)]
    [ValidateSet('MockJson','LocalTcp','DockerTcp','LocalNapas','DockerNapas','LocalPersistent','DockerPersistent')]
    [string]$Mode
)
$ErrorActionPreference = 'Stop'
# Chỉ chuyển binding cho giao dịch mới, không sửa phiên bản hoặc lịch sử cũ.
$connection = switch ($Mode) {
    'MockJson' { '60000000-0000-0000-0000-000000000001' }
    'LocalTcp' { '60000000-0000-0000-0000-000000000002' }
    'DockerTcp' { '60000000-0000-0000-0000-000000000003' }
    'LocalNapas' { '60000000-0000-0000-0000-000000000004' }
    'DockerNapas' { '60000000-0000-0000-0000-000000000005' }
    'LocalPersistent' { '60000000-0000-0000-0000-000000000006' }
    'DockerPersistent' { '60000000-0000-0000-0000-000000000007' }
}
$template = if ($Mode -eq 'MockJson') { '70000000-0000-0000-0000-000000000001' } else { '70000000-0000-0000-0000-000000000004' }
if ($Mode -in @('LocalNapas','DockerNapas','LocalPersistent','DockerPersistent')) { $template = '70000000-0000-0000-0000-000000000005' }
$sql = @"
BEGIN;
SELECT 1 FROM active_configuration_bindings WHERE environment='MOCK' AND transaction_type='RETAIL' FOR UPDATE;
INSERT INTO admin_audit_events(actor_id,entity_type,action,redacted_changes)
SELECT '10000000-0000-0000-0000-000000000001','active_configuration_bindings','LAB_TRANSPORT_SWITCH',
jsonb_build_object('source','local-admin-script','mode','$Mode','previousConnectionVersionId',connection_version_id,
'connectionVersionId','$connection','templateVersionId','$template')
FROM active_configuration_bindings WHERE environment='MOCK' AND transaction_type='RETAIL';
UPDATE active_configuration_bindings SET connection_version_id='$connection',message_template_version_id='$template',
updated_by='10000000-0000-0000-0000-000000000001',updated_at=now()
WHERE environment='MOCK' AND transaction_type='RETAIL';
COMMIT;
"@
Push-Location (Join-Path $PSScriptRoot '..')
try {
    # Dùng psql trong container; không in hoặc truyền mật khẩu lên dòng lệnh.
    $sql | docker compose --env-file .env -f infra/compose.yaml exec -T db psql -X -v ON_ERROR_STOP=1 -U acq -d acq_simulator
    if ($LASTEXITCODE -ne 0) { throw 'Không đổi được binding. Hãy chạy backend để Flyway áp dụng migration tương ứng (V4 cho TCP lab, V9 cho NAPAS Retail).' }
    Write-Host "Retail mới sử dụng $Mode. Giao dịch đã tạo giữ cấu hình cũ."
} finally { Pop-Location }
