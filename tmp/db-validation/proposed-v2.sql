-- File: V2__config_bindings_and_test_run_idempotency.sql

-- 1. Bảng chỉ định Cấu hình Mặc định cho Giao dịch Gốc (Retail, Cash, Balance)
CREATE TABLE active_configuration_bindings (
    environment varchar(10) NOT NULL CHECK (environment IN ('MOCK','WAY4')),
    transaction_type varchar(20) NOT NULL CHECK (transaction_type IN ('RETAIL','CASH','BALANCE_INQUIRY')),
    connection_version_id uuid NOT NULL,
    message_template_version_id uuid NOT NULL,
    updated_by uuid NOT NULL REFERENCES app_users(id),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (environment, transaction_type),
    FOREIGN KEY (connection_version_id, environment) 
        REFERENCES connection_versions(id, environment),
    FOREIGN KEY (message_template_version_id, environment, transaction_type) 
        REFERENCES message_template_versions(id, environment, transaction_type)
);

-- 2. Bảng chỉ định Mẫu bản tin & Chính sách Reversal gắn liền với Phiên bản Kết nối Gốc
-- Khóa ngoại message_template_version_id tham chiếu đúng hợp phần (id, environment, transaction_type) với transaction_type = 'REVERSAL'
CREATE TABLE reversal_configuration_bindings (
    environment varchar(10) NOT NULL CHECK (environment IN ('MOCK','WAY4')),
    original_connection_version_id uuid NOT NULL,
    transaction_type varchar(20) NOT NULL DEFAULT 'REVERSAL' CHECK (transaction_type = 'REVERSAL'),
    message_template_version_id uuid NOT NULL,
    reversal_policy_version_id uuid NOT NULL,
    updated_by uuid NOT NULL REFERENCES app_users(id),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (environment, original_connection_version_id),
    FOREIGN KEY (original_connection_version_id, environment) 
        REFERENCES connection_versions(id, environment),
    FOREIGN KEY (message_template_version_id, environment, transaction_type) 
        REFERENCES message_template_versions(id, environment, transaction_type),
    FOREIGN KEY (reversal_policy_version_id, environment) 
        REFERENCES reversal_policy_versions(id, environment)
);

-- 3. Bổ sung Chống trùng Idempotency cho Bảng test_runs (Đặt NOT NULL cho cơ sở dữ liệu mới)
ALTER TABLE test_runs
    ADD COLUMN idempotency_key varchar(128) NOT NULL CHECK (length(trim(idempotency_key)) > 0),
    ADD COLUMN request_hash varchar(64) NOT NULL CHECK (request_hash ~ '^[0-9a-f]{64}$');

CREATE UNIQUE INDEX uq_test_runs_idempotency 
    ON test_runs(requested_by, idempotency_key);

