-- Profile lab độc lập; không tự đổi binding. Nguồn: NAPAS Part II §7.2 và DE90 §6.
ALTER TABLE terminals ADD COLUMN acceptor_communication_code varchar(15);
INSERT INTO terminals(id,environment,code,communication_code,terminal_type,merchant_id,operator_name,name,acceptor_communication_code)
VALUES ('40000000-0000-0000-0000-000000000012','MOCK','ISO-LAB-ATM','LABATM01','ATM',NULL,'ACQ Lab','ATM ISO lab','ACQLABATM000001');
ALTER TABLE card_inputs DROP CONSTRAINT card_inputs_transaction_type_check;
ALTER TABLE card_inputs ADD CONSTRAINT card_inputs_transaction_type_check CHECK(transaction_type IN ('RETAIL','CASH','BALANCE_INQUIRY'));
ALTER TABLE card_inputs DROP CONSTRAINT card_inputs_terminal_type_check;
ALTER TABLE card_inputs ADD CONSTRAINT card_inputs_terminal_type_check CHECK(terminal_type IN ('POS','ATM'));
ALTER TABLE card_inputs ADD CONSTRAINT card_inputs_business_terminal_check CHECK((transaction_type<>'CASH' OR terminal_type='ATM') AND (transaction_type<>'RETAIL' OR terminal_type='POS'));
INSERT INTO connection_profiles(id,environment,code,name) VALUES
('50000000-0000-0000-0000-000000000012','MOCK','ACQ-ISO8583-LAB-V1','Bốn nghiệp vụ ISO/TCP NO_PIN không MAC');
INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by)
SELECT ('60000000-0000-0000-0000-'||lpad(n::text,12,'0'))::uuid,'50000000-0000-0000-0000-000000000012','MOCK',v,
jsonb_build_object('connector','ACQ_ISO8583_LAB_V1','host',host,'port',12347,'persistent',true,'timeoutMs',1000,'responseTimeoutMs',1500,'connectTimeoutMs',1000,'requiresPin',false,'requiresMac',false,'acquiringInstitutionId','999999','mcc','5999','acceptorLocation','ACQ TEST BANK          HANOI         VNM'),
'10000000-0000-0000-0000-000000000001'::uuid FROM (VALUES(12,1,'127.0.0.1'),(13,2,'mock')) AS t(n,v,host);
INSERT INTO message_template_versions(id,environment,code,version_no,transaction_type,definition,source_reference,created_by)
SELECT ('70000000-0000-0000-0000-'||lpad(n::text,12,'0'))::uuid,'MOCK','ACQ-ISO-LAB-'||type,1,type,
'{"protocol":"ACQ_ISO8583_LAB_V1","captureMode":"MAGSTRIPE_FIXTURE","pinMode":"NO_PIN","requiresMac":false}'::jsonb,
'NAPAS Part II §7.2; ngoại lệ lab: bỏ DE52/128, không kết nối ngoài', '10000000-0000-0000-0000-000000000001'::uuid
FROM (VALUES(12,'RETAIL'),(13,'CASH'),(14,'BALANCE_INQUIRY'),(15,'REVERSAL')) AS v(n,type);
INSERT INTO reversal_policy_versions(id,environment,code,version_no,rules,source_reference,created_by) VALUES
('80000000-0000-0000-0000-000000000012','MOCK','ACQ-ISO-LAB-MANUAL',1,
'{"enabled":true,"connector":"ACQ_ISO8583_LAB_V1","maxAgeSeconds":86400,"approvedOnly":true,"cashRequiresNotDispensed":true,"automatic":false}',
'Policy lab thủ công; ACK không xác nhận hoàn tiền; ngoại lệ bỏ MAC', '10000000-0000-0000-0000-000000000001');
INSERT INTO reversal_configuration_bindings(environment,original_connection_version_id,message_template_version_id,reversal_policy_version_id,updated_by)
SELECT 'MOCK',id,'70000000-0000-0000-0000-000000000015','80000000-0000-0000-0000-000000000012','10000000-0000-0000-0000-000000000001'
FROM connection_versions WHERE id IN ('60000000-0000-0000-0000-000000000012','60000000-0000-0000-0000-000000000013');

