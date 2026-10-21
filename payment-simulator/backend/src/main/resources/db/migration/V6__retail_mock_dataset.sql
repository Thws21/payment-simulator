-- V6: Bổ sung dữ liệu danh mục Retail thử nghiệm, chỉ dùng MOCK và VND.
-- Không sửa seed cũ, cấu hình đang active hoặc snapshot giao dịch đã tạo.
-- Tài khoản dưới đây thuộc quyết toán Merchant, không phải tài khoản đích gửi trong Purchase.
CREATE TABLE merchant_settlement_accounts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    environment varchar(10) NOT NULL CHECK (environment = 'MOCK'),
    merchant_id uuid NOT NULL,
    code varchar(80) NOT NULL,
    bank_code varchar(30) NOT NULL,
    account_number varchar(28) NOT NULL CHECK (account_number ~ '^[0-9]{1,28}$'),
    account_name varchar(200) NOT NULL,
    currency char(3) NOT NULL CHECK (currency = 'VND'),
    is_default boolean NOT NULL DEFAULT true,
    active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (merchant_id, environment) REFERENCES merchants(id, environment),
    UNIQUE (environment, code),
    UNIQUE (environment, bank_code, account_number)
);
-- Mỗi Merchant chỉ có tối đa một tài khoản quyết toán mặc định đang hoạt động.
CREATE UNIQUE INDEX merchant_settlement_accounts_one_default
    ON merchant_settlement_accounts(merchant_id, environment)
    WHERE active AND is_default;

INSERT INTO merchants(id,environment,code,communication_code,name) VALUES ('30000000-0000-0000-0000-000000000101','MOCK','RETAIL-V1-M01','SIMMER000000001','Cửa hàng An Bình');
INSERT INTO merchants(id,environment,code,communication_code,name) VALUES ('30000000-0000-0000-0000-000000000102','MOCK','RETAIL-V1-M02','SIMMER000000002','Siêu thị Minh An');
INSERT INTO merchants(id,environment,code,communication_code,name) VALUES ('30000000-0000-0000-0000-000000000103','MOCK','RETAIL-V1-M03','SIMMER000000003','Nhà sách Ánh Dương');
INSERT INTO merchants(id,environment,code,communication_code,name) VALUES ('30000000-0000-0000-0000-000000000104','MOCK','RETAIL-V1-M04','SIMMER000000004','Cửa hàng Gia Hưng');
INSERT INTO merchants(id,environment,code,communication_code,name) VALUES ('30000000-0000-0000-0000-000000000105','MOCK','RETAIL-V1-M05','SIMMER000000005','Dịch vụ Thành Công');

-- Reference trỏ tới catalog fixture; provider đọc dữ liệu thẻ/PIN chưa triển khai.
INSERT INTO test_profiles(id,environment,code,display_name,masked_identifier,credential_ref) VALUES ('20000000-0000-0000-0000-000000000101','MOCK','RETAIL-V1-C01','Nguồn thử Retail 01','************0014','mock-retail:v1:card-01');
INSERT INTO test_profiles(id,environment,code,display_name,masked_identifier,credential_ref) VALUES ('20000000-0000-0000-0000-000000000102','MOCK','RETAIL-V1-C02','Nguồn thử Retail 02','************0022','mock-retail:v1:card-02');
INSERT INTO test_profiles(id,environment,code,display_name,masked_identifier,credential_ref) VALUES ('20000000-0000-0000-0000-000000000103','MOCK','RETAIL-V1-C03','Nguồn thử Retail 03','************0030','mock-retail:v1:card-03');
INSERT INTO test_profiles(id,environment,code,display_name,masked_identifier,credential_ref) VALUES ('20000000-0000-0000-0000-000000000104','MOCK','RETAIL-V1-C04','Nguồn thử Retail 04','************0048','mock-retail:v1:card-04');
INSERT INTO test_profiles(id,environment,code,display_name,masked_identifier,credential_ref) VALUES ('20000000-0000-0000-0000-000000000105','MOCK','RETAIL-V1-C05','Nguồn thử Retail 05','************0055','mock-retail:v1:card-05');

-- POS mới dùng ID giao tiếp 8 ký tự; capability dự kiến nằm trong catalog, chưa công bố qua API.
INSERT INTO terminals(id,environment,code,communication_code,terminal_type,merchant_id,name,defaults) VALUES ('40000000-0000-0000-0000-000000000101','MOCK','RETAIL-V1-P01','00010001','POS','30000000-0000-0000-0000-000000000101','POS 01 — Cửa hàng An Bình','{"datasetCode":"RETAIL-V1","currency":"VND","minorUnits":0}'::jsonb);
INSERT INTO terminals(id,environment,code,communication_code,terminal_type,merchant_id,name,defaults) VALUES ('40000000-0000-0000-0000-000000000102','MOCK','RETAIL-V1-P02','00010002','POS','30000000-0000-0000-0000-000000000101','POS 02 — Cửa hàng An Bình','{"datasetCode":"RETAIL-V1","currency":"VND","minorUnits":0}'::jsonb);
INSERT INTO terminals(id,environment,code,communication_code,terminal_type,merchant_id,name,defaults) VALUES ('40000000-0000-0000-0000-000000000103','MOCK','RETAIL-V1-P03','00020001','POS','30000000-0000-0000-0000-000000000102','POS 01 — Siêu thị Minh An','{"datasetCode":"RETAIL-V1","currency":"VND","minorUnits":0}'::jsonb);
INSERT INTO terminals(id,environment,code,communication_code,terminal_type,merchant_id,name,defaults) VALUES ('40000000-0000-0000-0000-000000000104','MOCK','RETAIL-V1-P04','00020002','POS','30000000-0000-0000-0000-000000000102','POS 02 — Siêu thị Minh An','{"datasetCode":"RETAIL-V1","currency":"VND","minorUnits":0}'::jsonb);
INSERT INTO terminals(id,environment,code,communication_code,terminal_type,merchant_id,name,defaults) VALUES ('40000000-0000-0000-0000-000000000105','MOCK','RETAIL-V1-P05','00030001','POS','30000000-0000-0000-0000-000000000103','POS 01 — Nhà sách Ánh Dương','{"datasetCode":"RETAIL-V1","currency":"VND","minorUnits":0}'::jsonb);
INSERT INTO terminals(id,environment,code,communication_code,terminal_type,merchant_id,name,defaults) VALUES ('40000000-0000-0000-0000-000000000106','MOCK','RETAIL-V1-P06','00030002','POS','30000000-0000-0000-0000-000000000103','POS 02 — Nhà sách Ánh Dương','{"datasetCode":"RETAIL-V1","currency":"VND","minorUnits":0}'::jsonb);
INSERT INTO terminals(id,environment,code,communication_code,terminal_type,merchant_id,name,defaults) VALUES ('40000000-0000-0000-0000-000000000107','MOCK','RETAIL-V1-P07','00040001','POS','30000000-0000-0000-0000-000000000104','POS 01 — Cửa hàng Gia Hưng','{"datasetCode":"RETAIL-V1","currency":"VND","minorUnits":0}'::jsonb);
INSERT INTO terminals(id,environment,code,communication_code,terminal_type,merchant_id,name,defaults) VALUES ('40000000-0000-0000-0000-000000000108','MOCK','RETAIL-V1-P08','00040002','POS','30000000-0000-0000-0000-000000000104','POS 02 — Cửa hàng Gia Hưng','{"datasetCode":"RETAIL-V1","currency":"VND","minorUnits":0}'::jsonb);
INSERT INTO terminals(id,environment,code,communication_code,terminal_type,merchant_id,name,defaults) VALUES ('40000000-0000-0000-0000-000000000109','MOCK','RETAIL-V1-P09','00050001','POS','30000000-0000-0000-0000-000000000105','POS 01 — Dịch vụ Thành Công','{"datasetCode":"RETAIL-V1","currency":"VND","minorUnits":0}'::jsonb);
INSERT INTO terminals(id,environment,code,communication_code,terminal_type,merchant_id,name,defaults) VALUES ('40000000-0000-0000-0000-000000000110','MOCK','RETAIL-V1-P10','00050002','POS','30000000-0000-0000-0000-000000000105','POS 02 — Dịch vụ Thành Công','{"datasetCode":"RETAIL-V1","currency":"VND","minorUnits":0}'::jsonb);

-- Dữ liệu nhận quyết toán chuẩn bị cho màn hình Merchant; chưa có hạch toán số dư hay API chỉnh sửa.
INSERT INTO merchant_settlement_accounts(id,environment,merchant_id,code,bank_code,account_number,account_name,currency) VALUES ('90000000-0000-0000-0000-000000000101','MOCK','30000000-0000-0000-0000-000000000101','RETAIL-V1-A01','MOCKBANK','990000000001','Cửa hàng An Bình','VND');
INSERT INTO merchant_settlement_accounts(id,environment,merchant_id,code,bank_code,account_number,account_name,currency) VALUES ('90000000-0000-0000-0000-000000000102','MOCK','30000000-0000-0000-0000-000000000102','RETAIL-V1-A02','MOCKBANK','990000000002','Siêu thị Minh An','VND');
INSERT INTO merchant_settlement_accounts(id,environment,merchant_id,code,bank_code,account_number,account_name,currency) VALUES ('90000000-0000-0000-0000-000000000103','MOCK','30000000-0000-0000-0000-000000000103','RETAIL-V1-A03','MOCKBANK','990000000003','Nhà sách Ánh Dương','VND');
INSERT INTO merchant_settlement_accounts(id,environment,merchant_id,code,bank_code,account_number,account_name,currency) VALUES ('90000000-0000-0000-0000-000000000104','MOCK','30000000-0000-0000-0000-000000000104','RETAIL-V1-A04','MOCKBANK','990000000004','Cửa hàng Gia Hưng','VND');
INSERT INTO merchant_settlement_accounts(id,environment,merchant_id,code,bank_code,account_number,account_name,currency) VALUES ('90000000-0000-0000-0000-000000000105','MOCK','30000000-0000-0000-0000-000000000105','RETAIL-V1-A05','MOCKBANK','990000000005','Dịch vụ Thành Công','VND');
