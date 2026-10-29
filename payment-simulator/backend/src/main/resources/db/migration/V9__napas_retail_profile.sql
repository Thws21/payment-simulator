-- Profile lab mới; không đổi binding hoặc lịch sử cũ. Không có khóa PIN/MAC giả.
CREATE TABLE napas_stan_counters (
    acquirer varchar(11) NOT NULL,
    utc_day date NOT NULL,
    last_value integer NOT NULL CHECK(last_value BETWEEN 1 AND 999999),
    PRIMARY KEY(acquirer,utc_day)
);
INSERT INTO connection_profiles(id,environment,code,name,active) VALUES
('50000000-0000-0000-0000-000000000004','MOCK','NAPAS-RETAIL-V1','NAPAS Retail v1 — thẻ từ NO_PIN lab',true);
INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by) VALUES
('60000000-0000-0000-0000-000000000004','50000000-0000-0000-0000-000000000004','MOCK',1,
 '{"connector":"NAPAS_RETAIL_V1","host":"127.0.0.1","port":12346,"timeoutMs":3000,"requiresPin":false,"requiresMac":false,"acquiringInstitutionId":"999999","mcc":"5999","acceptorLocation":"ACQ TEST BANK          HANOI         VNM"}',
 '10000000-0000-0000-0000-000000000001'),
('60000000-0000-0000-0000-000000000005','50000000-0000-0000-0000-000000000004','MOCK',2,
 '{"connector":"NAPAS_RETAIL_V1","host":"host.docker.internal","port":12346,"timeoutMs":3000,"requiresPin":false,"requiresMac":false,"acquiringInstitutionId":"999999","mcc":"5999","acceptorLocation":"ACQ TEST BANK          HANOI         VNM"}',
 '10000000-0000-0000-0000-000000000001');
INSERT INTO message_template_versions(id,environment,code,version_no,transaction_type,definition,source_reference,created_by) VALUES
('70000000-0000-0000-0000-000000000005','MOCK','NAPAS-RETAIL-V1',1,'RETAIL',
 '{"protocol":"NAPAS_RETAIL_V1","captureMode":"MAGSTRIPE_FIXTURE","pinMode":"NO_PIN","secondaryBitmap":true,"de55Encoding":"binary","wireAmountDecimals":2}',
 'NAPAS Part II v1.0 24/07/2017 §6/§7.2.2.2; quy ước lab, chưa xác nhận kết nối ngoài',
 '10000000-0000-0000-0000-000000000001');
