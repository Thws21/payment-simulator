-- Phiên bản mới để bật TCP lâu dài, không thay đổi lịch sử hoặc binding cũ.
INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by)
SELECT '60000000-0000-0000-0000-000000000006',profile_id,environment,3,
 settings || '{"persistent":true,"connectTimeoutMs":3000,"writeTimeoutMs":3000,"responseTimeoutMs":3000}'::jsonb,created_by
FROM connection_versions WHERE id='60000000-0000-0000-0000-000000000004';
INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by)
SELECT '60000000-0000-0000-0000-000000000007',profile_id,environment,4,
 settings || '{"persistent":true,"connectTimeoutMs":3000,"writeTimeoutMs":3000,"responseTimeoutMs":3000}'::jsonb,created_by
FROM connection_versions WHERE id='60000000-0000-0000-0000-000000000005';
CREATE UNIQUE INDEX uq_napas_correlation ON transaction_executions
 (connection_version_id,(correlation_data->'verification'->>'key'))
 WHERE correlation_data->'verification'->>'key' IS NOT NULL;
