-- Chỉ đổi binding cho ý định mới; phiên bản, execution và snapshot cũ được giữ nguyên.
INSERT INTO admin_audit_events(actor_id,entity_type,action,redacted_changes)
SELECT '10000000-0000-0000-0000-000000000001','active_configuration_bindings','RETIRE_JSON_TRANSPORT',
jsonb_build_object('transactionType',b.transaction_type,'previousConnectionVersionId',b.connection_version_id,
    'connectionVersionId','60000000-0000-0000-0000-000000000012')
FROM active_configuration_bindings b JOIN connection_versions c ON c.id=b.connection_version_id
WHERE b.environment='MOCK' AND c.settings->>'connector'='MOCK_JSON';

UPDATE active_configuration_bindings b
SET connection_version_id='60000000-0000-0000-0000-000000000012',
    message_template_version_id=CASE b.transaction_type
        WHEN 'RETAIL' THEN '70000000-0000-0000-0000-000000000012'::uuid
        WHEN 'CASH' THEN '70000000-0000-0000-0000-000000000013'::uuid
        WHEN 'BALANCE_INQUIRY' THEN '70000000-0000-0000-0000-000000000014'::uuid END,
    updated_by='10000000-0000-0000-0000-000000000001',updated_at=now()
FROM connection_versions c WHERE c.id=b.connection_version_id
AND b.environment='MOCK' AND c.settings->>'connector'='MOCK_JSON'
AND b.transaction_type IN ('RETAIL','CASH','BALANCE_INQUIRY');
