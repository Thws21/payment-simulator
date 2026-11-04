-- Quyền chuẩn bị lần gửi đầu; không phải send_attempt và không chứa dữ liệu thẻ.
CREATE TABLE execution_dispatch_claims (
    execution_id uuid PRIMARY KEY REFERENCES transaction_executions(id),
    token uuid NOT NULL UNIQUE,
    claimed_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
