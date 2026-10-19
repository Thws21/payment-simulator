-- Cấu hình thử TCP riêng; không thay đổi binding MOCK_JSON đang sử dụng.
CREATE SEQUENCE lab_retail_reference_seq MAXVALUE 999999999999 NO CYCLE;
INSERT INTO connection_profiles(id,environment,code,name,active) VALUES
('50000000-0000-0000-0000-000000000003','MOCK','TCP-LAB','ISO 8583 TCP lab — chưa có PIN/MAC',true);
INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by) VALUES
('60000000-0000-0000-0000-000000000002','50000000-0000-0000-0000-000000000003','MOCK',1,
 '{"connector":"ISO8583_TCP_LAB","host":"127.0.0.1","port":12345,"timeoutMs":3000}','10000000-0000-0000-0000-000000000001'),
('60000000-0000-0000-0000-000000000003','50000000-0000-0000-0000-000000000003','MOCK',2,
 '{"connector":"ISO8583_TCP_LAB","host":"host.docker.internal","port":12345,"timeoutMs":3000}','10000000-0000-0000-0000-000000000001');
INSERT INTO message_template_versions(id,environment,code,version_no,transaction_type,definition,source_reference,created_by) VALUES
('70000000-0000-0000-0000-000000000004','MOCK','RETAIL-TCP-LAB',1,'RETAIL',
 '{"protocol":"ISO8583_TCP_LAB","fields":[3,4,7,11,37,49],"wireAmountDecimals":2,"pinMac":false}',
 'Bài thử transport ISO 8583 tối giản; không phải profile NAPAS đầy đủ','10000000-0000-0000-0000-000000000001');
