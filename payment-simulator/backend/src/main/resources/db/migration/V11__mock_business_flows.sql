-- Profile nghiệp vụ giả lập có phiên bản; không giả vờ có PIN/MAC NAPAS.
INSERT INTO connection_profiles(id,environment,code,name) VALUES
('50000000-0000-0000-0000-000000000009','MOCK','MVP-JSON-V1','Nghiệp vụ MVP qua JSON mock');
INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by) VALUES
('60000000-0000-0000-0000-000000000009','50000000-0000-0000-0000-000000000009','MOCK',1,
 '{"connector":"MOCK_JSON","timeoutMs":1000,"policy":"MVP_JSON_V1"}','10000000-0000-0000-0000-000000000001');
INSERT INTO message_template_versions(id,environment,code,version_no,transaction_type,definition,source_reference,created_by) VALUES
('70000000-0000-0000-0000-000000000009','MOCK','MVP-CASH',1,'CASH','{"protocol":"MOCK_JSON","implemented":true}','Quy ước MVP JSON mock, không phải NAPAS','10000000-0000-0000-0000-000000000001'),
('70000000-0000-0000-0000-000000000010','MOCK','MVP-BALANCE',1,'BALANCE_INQUIRY','{"protocol":"MOCK_JSON","implemented":true}','Quy ước MVP JSON mock, không phải NAPAS','10000000-0000-0000-0000-000000000001'),
('70000000-0000-0000-0000-000000000011','MOCK','MVP-REVERSAL',1,'REVERSAL','{"protocol":"MOCK_JSON","implemented":true}','ACK mock không xác nhận hoàn tiền','10000000-0000-0000-0000-000000000001');
INSERT INTO active_configuration_bindings(environment,transaction_type,connection_version_id,message_template_version_id,updated_by) VALUES
('MOCK','CASH','60000000-0000-0000-0000-000000000009','70000000-0000-0000-0000-000000000009','10000000-0000-0000-0000-000000000001'),
('MOCK','BALANCE_INQUIRY','60000000-0000-0000-0000-000000000009','70000000-0000-0000-0000-000000000010','10000000-0000-0000-0000-000000000001');
INSERT INTO reversal_policy_versions(id,environment,code,version_no,rules,source_reference,created_by) VALUES
('80000000-0000-0000-0000-000000000002','MOCK','MVP-MANUAL-JSON',1,
 '{"enabled":true,"connector":"MOCK_JSON","maxAgeSeconds":86400,"approvedOnly":true,"cashRequiresNotDispensed":true,"automatic":false}',
 'Policy mock V1: một reversal toàn phần, gốc approved đúng hạn trong 24 giờ; Cash chỉ khi không trả tiền',
 '10000000-0000-0000-0000-000000000001');
INSERT INTO reversal_configuration_bindings(environment,original_connection_version_id,message_template_version_id,reversal_policy_version_id,updated_by) VALUES
('MOCK','60000000-0000-0000-0000-000000000001','70000000-0000-0000-0000-000000000011','80000000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000001'),
('MOCK','60000000-0000-0000-0000-000000000009','70000000-0000-0000-0000-000000000011','80000000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000001');
-- Reversal tham chiếu nguồn từ execution gốc, không tiêu thụ lại card_input dùng một lần.
ALTER TABLE transaction_executions DROP CONSTRAINT execution_requires_card_source;
ALTER TABLE transaction_executions ADD CONSTRAINT execution_requires_card_source CHECK (
    source_profile_id IS NOT NULL OR card_input_id IS NOT NULL
    OR (transaction_type='REVERSAL' AND original_execution_id IS NOT NULL));
