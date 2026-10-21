-- V8: Lưu nguồn thẻ chuẩn bị ở backend; không đưa PAN/track vào execution snapshot.
CREATE TABLE card_inputs (
    id uuid PRIMARY KEY,
    requested_by uuid NOT NULL REFERENCES app_users(id),
    environment varchar(10) NOT NULL CHECK (environment='MOCK'),
    transaction_type varchar(20) NOT NULL CHECK (transaction_type='RETAIL'),
    terminal_id uuid NOT NULL,
    terminal_type varchar(10) NOT NULL DEFAULT 'POS' CHECK (terminal_type='POS'),
    source_profile_id uuid,
    capture_mode varchar(30) NOT NULL CHECK (capture_mode IN ('MANUAL_PAN','MAGSTRIPE_FIXTURE','ICC_FIXTURE')),
    pin_mode varchar(30) NOT NULL CHECK (pin_mode='NO_PIN'),
    masked_pan varchar(25) NOT NULL,
    encrypted_payload bytea NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL,
    FOREIGN KEY (terminal_id,environment,terminal_type) REFERENCES terminals(id,environment,terminal_type),
    FOREIGN KEY (source_profile_id,environment) REFERENCES test_profiles(id,environment),
    CHECK (expires_at>created_at),
    CHECK ((capture_mode='MANUAL_PAN' AND source_profile_id IS NULL)
        OR (capture_mode<>'MANUAL_PAN' AND source_profile_id IS NOT NULL))
);
CREATE INDEX card_inputs_owner_expiry ON card_inputs(requested_by,expires_at);
ALTER TABLE transaction_executions ADD COLUMN card_input_id uuid UNIQUE REFERENCES card_inputs(id);
ALTER TABLE transaction_executions ALTER COLUMN source_profile_id DROP NOT NULL;
ALTER TABLE transaction_executions ADD CONSTRAINT execution_requires_card_source
    CHECK (source_profile_id IS NOT NULL OR card_input_id IS NOT NULL);
