-- V3: Dữ liệu demo MOCK. Không đoán địa chỉ, MTI hoặc chính sách WAY4.
-- Mật khẩu được bootstrap bằng biến môi trường và BCrypt; không chứa mật khẩu thuần trong migration.
INSERT INTO app_users(id,username,password_hash,role) VALUES
('10000000-0000-0000-0000-000000000001','admin','!BOOTSTRAP_REQUIRED!','ADMIN'),
('10000000-0000-0000-0000-000000000002','tester','!BOOTSTRAP_REQUIRED!','TESTER');
INSERT INTO test_profiles(id,environment,code,display_name,masked_identifier,credential_ref) VALUES
('20000000-0000-0000-0000-000000000001','MOCK','MOCK-SOURCE','Nguồn thử MOCK','****1111','mock-fixture:v1');
INSERT INTO merchants(id,environment,code,communication_code,name) VALUES
('30000000-0000-0000-0000-000000000001','MOCK','MOCK-SHOP','MOCK-MERCHANT','Cửa hàng mô phỏng');
INSERT INTO terminals(id,environment,code,communication_code,terminal_type,merchant_id,operator_name,name) VALUES
('40000000-0000-0000-0000-000000000001','MOCK','MOCK-POS','MOCK-POS-01','POS','30000000-0000-0000-0000-000000000001',NULL,'POS mô phỏng'),
('40000000-0000-0000-0000-000000000002','MOCK','MOCK-ATM','MOCK-ATM-01','ATM',NULL,'Đơn vị mô phỏng','ATM mô phỏng');
INSERT INTO connection_profiles(id,environment,code,name,active) VALUES
('50000000-0000-0000-0000-000000000001','MOCK','LOCAL-MOCK','Bộ kết nối giả lập trong ứng dụng',true),
('50000000-0000-0000-0000-000000000002','WAY4','TRAINING-UNCONFIGURED','WAY4 — chưa được cấp cấu hình',false);
INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by) VALUES
('60000000-0000-0000-0000-000000000001','50000000-0000-0000-0000-000000000001','MOCK',1,
 '{"connector":"MOCK_JSON","timeoutMs":5000,"outcome":"APPROVED"}','10000000-0000-0000-0000-000000000001');
INSERT INTO message_template_versions(id,environment,code,version_no,transaction_type,definition,source_reference,created_by) VALUES
('70000000-0000-0000-0000-000000000001','MOCK','MOCK-RETAIL',1,'RETAIL','{"protocol":"MOCK_JSON"}','Quy ước mock nội bộ; không phải ISO 8583','10000000-0000-0000-0000-000000000001'),
('70000000-0000-0000-0000-000000000002','MOCK','MOCK-CASH',1,'CASH','{"protocol":"MOCK_JSON","implemented":false}','Dữ liệu chuẩn bị; chưa triển khai Cash','10000000-0000-0000-0000-000000000001'),
('70000000-0000-0000-0000-000000000003','MOCK','MOCK-BALANCE',1,'BALANCE_INQUIRY','{"protocol":"MOCK_JSON","implemented":false}','Dữ liệu chuẩn bị; chưa triển khai Balance','10000000-0000-0000-0000-000000000001');
INSERT INTO reversal_policy_versions(id,environment,code,version_no,rules,source_reference,created_by) VALUES
('80000000-0000-0000-0000-000000000001','MOCK','MOCK-REVERSAL-DISABLED',1,
 '{"enabled":false,"reason":"Chưa triển khai trong Slice 1"}','Chính sách mock; không áp dụng WAY4','10000000-0000-0000-0000-000000000001');
INSERT INTO active_configuration_bindings(environment,transaction_type,connection_version_id,message_template_version_id,updated_by) VALUES
('MOCK','RETAIL','60000000-0000-0000-0000-000000000001','70000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001');
INSERT INTO test_case_versions(code,version_no,title,transaction_type,input_definition,expected_result,created_by) VALUES
('MOCK-RETAIL-APPROVED',1,'Retail được mock chấp nhận','RETAIL',
 '{"sourceProfileId":"20000000-0000-0000-0000-000000000001","terminalId":"40000000-0000-0000-0000-000000000001","amountMinor":"500000","currency":"VND"}',
 '{"businessOutcome":"APPROVED"}','10000000-0000-0000-0000-000000000001'),
('MOCK-CASH-PLANNED',1,'Cash — dành cho slice sau','CASH','{"implemented":false}',
 '{"businessOutcome":"APPROVED"}','10000000-0000-0000-0000-000000000001'),
('MOCK-BALANCE-PLANNED',1,'Balance — dành cho slice sau','BALANCE_INQUIRY','{"implemented":false}',
 '{"businessOutcome":"APPROVED"}','10000000-0000-0000-0000-000000000001');
