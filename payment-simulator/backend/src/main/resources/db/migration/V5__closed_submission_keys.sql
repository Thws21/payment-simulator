-- Khép khóa chưa tạo execution để yêu cầu đến trễ không thể tạo giao dịch.
-- Khóa được giữ lâu dài như khóa chống trùng của execution.
CREATE TABLE closed_submission_keys (
    requested_by uuid NOT NULL REFERENCES app_users(id),
    idempotency_key varchar(128) NOT NULL,
    closed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (requested_by, idempotency_key)
);
