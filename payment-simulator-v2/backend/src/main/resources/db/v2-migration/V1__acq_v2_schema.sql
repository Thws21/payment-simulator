-- Baseline chỉ dành cho database v2 mới; không nâng cấp hoặc xóa schema cũ.
CREATE TABLE users (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    username varchar(50) COLLATE "C" NOT NULL UNIQUE CHECK (username ~ '^[A-Za-z0-9._-]{3,50}$'),
    display_name varchar(100) NOT NULL CHECK (length(trim(display_name)) > 0),
    password_hash text NOT NULL,
    role varchar(10) NOT NULL CHECK (role IN ('ADMIN','TESTER')),
    status varchar(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','LOCKED','DELETED')),
    auth_version bigint NOT NULL DEFAULT 1 CHECK (auth_version > 0),
    created_by uuid REFERENCES users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    CHECK ((status = 'DELETED') = (deleted_at IS NOT NULL))
);

CREATE TABLE merchants (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    mid varchar(15) NOT NULL UNIQUE CHECK (mid ~ '^[ -~]{15}$'),
    name varchar(200) NOT NULL CHECK (length(trim(name)) > 0),
    mcc varchar(4) NOT NULL CHECK (mcc ~ '^[0-9]{4}$'),
    location varchar(40) NOT NULL CHECK (location ~ '^[ -~]{1,40}$'),
    active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE terminals (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name varchar(200) NOT NULL CHECK (length(trim(name)) > 0),
    terminal_type varchar(3) NOT NULL CHECK (terminal_type IN ('POS','ATM')),
    tid varchar(8) NOT NULL UNIQUE CHECK (tid ~ '^[ -~]{8}$'),
    merchant_id uuid REFERENCES merchants(id),
    operator_name varchar(200),
    acceptor_id varchar(15),
    mcc varchar(4),
    location varchar(40) NOT NULL CHECK (location ~ '^[ -~]{1,40}$'),
    active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK ((terminal_type = 'POS' AND merchant_id IS NOT NULL AND operator_name IS NULL AND acceptor_id IS NULL AND mcc IS NULL)
        OR (terminal_type = 'ATM' AND merchant_id IS NULL AND operator_name IS NOT NULL
            AND acceptor_id IS NOT NULL AND mcc IS NOT NULL AND length(trim(operator_name)) > 0
            AND acceptor_id ~ '^[ -~]{15}$' AND mcc ~ '^[0-9]{4}$'))
);

CREATE TABLE test_cards (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name varchar(200) NOT NULL CHECK (length(trim(name)) > 0),
    masked_pan varchar(32) NOT NULL CHECK (masked_pan ~ '^\*+[0-9]{4}$'),
    protected_payload bytea NOT NULL,
    active boolean NOT NULL DEFAULT true,
    created_by uuid NOT NULL REFERENCES users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE transactions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    transaction_type varchar(20) NOT NULL CHECK (transaction_type IN ('RETAIL','CASH','BALANCE_INQUIRY','MINI_STATEMENT','REVERSAL')),
    requested_by uuid NOT NULL REFERENCES users(id),
    terminal_id uuid NOT NULL REFERENCES terminals(id),
    test_card_id uuid NOT NULL REFERENCES test_cards(id),
    original_transaction_id uuid UNIQUE REFERENCES transactions(id),
    amount_minor bigint,
    transaction_snapshot jsonb NOT NULL CHECK (jsonb_typeof(transaction_snapshot) = 'object'),
    iso_context jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(iso_context) = 'object'),
    CHECK ((transaction_type IN ('RETAIL','CASH','REVERSAL') AND amount_minor IS NOT NULL AND amount_minor > 0 AND amount_minor <= 9999999999)
        OR (transaction_type IN ('BALANCE_INQUIRY','MINI_STATEMENT') AND amount_minor IS NULL)),
    CHECK ((transaction_type = 'REVERSAL') = (original_transaction_id IS NOT NULL)),
    CHECK (original_transaction_id IS NULL OR original_transaction_id <> id)
);

CREATE TABLE transaction_processing (
    transaction_id uuid PRIMARY KEY REFERENCES transactions(id),
    delivery_status varchar(30) NOT NULL DEFAULT 'ACCEPTED' CHECK (delivery_status IN
        ('ACCEPTED','SENDING','WAITING_RESPONSE','FAILED_NOT_SENT','SENT_UNKNOWN','TIMED_OUT','RESPONSE_RECEIVED')),
    dispatch_token uuid,
    accepted_at timestamptz NOT NULL DEFAULT now(),
    send_started_at timestamptz,
    response_deadline_at timestamptz,
    timed_out_at timestamptz,
    response_received_at timestamptz,
    CHECK (response_deadline_at IS NULL OR (send_started_at IS NOT NULL AND response_deadline_at >= send_started_at)),
    CHECK (delivery_status NOT IN ('SENDING','WAITING_RESPONSE','SENT_UNKNOWN','TIMED_OUT')
        OR (send_started_at IS NOT NULL AND response_deadline_at IS NOT NULL)),
    CHECK (delivery_status <> 'TIMED_OUT' OR timed_out_at IS NOT NULL),
    CHECK (delivery_status <> 'RESPONSE_RECEIVED' OR response_received_at IS NOT NULL)
);

CREATE TABLE transaction_results (
    transaction_id uuid PRIMARY KEY REFERENCES transactions(id),
    business_outcome varchar(20) CHECK (business_outcome IN ('NOT_EVALUATED','UNKNOWN','APPROVED','DECLINED')),
    cash_outcome varchar(20) CHECK (cash_outcome IN ('NOT_ATTEMPTED','FULL_DISPENSED','NOT_DISPENSED')),
    reversal_outcome varchar(20) CHECK (reversal_outcome IN ('NOT_EVALUATED','UNKNOWN','ACKNOWLEDGED','REJECTED')),
    response_code varchar(2),
    result_message_id uuid,
    result_data jsonb CHECK (jsonb_typeof(result_data) = 'object'),
    review_status varchar(10) NOT NULL DEFAULT 'NONE' CHECK (review_status IN ('NONE','REQUIRED','REVIEWED')),
    CHECK (cash_outcome IS NULL OR cash_outcome = 'NOT_ATTEMPTED' OR business_outcome = 'APPROVED')
);

CREATE TABLE submissions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id uuid NOT NULL REFERENCES users(id),
    idempotency_key uuid NOT NULL,
    command_type varchar(30) NOT NULL CHECK (command_type IN ('CREATE_TRANSACTION','CREATE_REVERSAL','RECORD_CASH_RESULT')),
    request_hash varchar(64) NOT NULL CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    transaction_id uuid NOT NULL REFERENCES transactions(id),
    result_snapshot jsonb NOT NULL CHECK (jsonb_typeof(result_snapshot) = 'object'),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (actor_id, idempotency_key)
);

CREATE TABLE send_attempts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    transaction_id uuid NOT NULL UNIQUE REFERENCES transactions(id),
    started_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz,
    result varchar(20) NOT NULL DEFAULT 'STARTED' CHECK (result IN ('STARTED','WRITE_COMPLETED','FAILED_NOT_SENT','SENT_UNKNOWN')),
    error_code varchar(100),
    error_summary text,
    CHECK (finished_at IS NULL OR finished_at >= started_at)
);

CREATE TABLE messages (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    transaction_id uuid REFERENCES transactions(id),
    direction varchar(10) NOT NULL CHECK (direction IN ('OUTBOUND','INBOUND')),
    mti varchar(4) CHECK (mti ~ '^[0-9]{4}$'),
    safe_fields jsonb NOT NULL CHECK (jsonb_typeof(safe_fields) = 'object'),
    parse_status varchar(10) NOT NULL CHECK (parse_status IN ('VALID','INVALID','UNKNOWN')),
    parse_error text,
    fingerprint varchar(64) CHECK (fingerprint ~ '^[0-9a-f]{64}$'),
    observed_at timestamptz NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    CHECK (direction <> 'OUTBOUND' OR transaction_id IS NOT NULL),
    CHECK (direction <> 'OUTBOUND' OR fingerprint IS NULL)
);
ALTER TABLE transaction_results ADD CONSTRAINT result_message_fk FOREIGN KEY (result_message_id) REFERENCES messages(id);

CREATE TABLE events (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transaction_id uuid REFERENCES transactions(id),
    message_id uuid REFERENCES messages(id),
    actor_id uuid REFERENCES users(id),
    event_type varchar(100) NOT NULL,
    details jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(details) = 'object'),
    occurred_at timestamptz NOT NULL DEFAULT now(),
    CHECK (event_type <> 'RESPONSE_APPLIED' OR (transaction_id IS NOT NULL AND message_id IS NOT NULL))
);
CREATE UNIQUE INDEX one_application_per_message ON events(message_id) WHERE event_type = 'RESPONSE_APPLIED';

CREATE TABLE transaction_reviews (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    transaction_id uuid NOT NULL REFERENCES transactions(id),
    reviewed_by uuid NOT NULL REFERENCES users(id),
    action varchar(20) NOT NULL CHECK (action IN ('NOTE_ADDED','MARKED_REVIEWED')),
    note varchar(2000) NOT NULL CHECK (length(trim(note)) BETWEEN 1 AND 2000),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE stan_counters (
    utc_day date PRIMARY KEY,
    last_value integer NOT NULL CHECK (last_value BETWEEN 1 AND 999999)
);

CREATE INDEX transaction_actor ON transactions(requested_by);
CREATE INDEX transaction_terminal ON transactions(terminal_id);
CREATE INDEX transaction_card ON transactions(test_card_id);
CREATE INDEX transaction_recent ON transaction_processing(accepted_at DESC, transaction_id);
CREATE INDEX message_timeline ON messages(transaction_id, recorded_at, id);
CREATE INDEX event_timeline ON events(transaction_id, id);
CREATE INDEX review_timeline ON transaction_reviews(transaction_id, created_at, id);
CREATE INDEX transaction_iso_context ON transactions USING gin(iso_context);

-- Nhật ký và receipt bất biến; certainty lần gửi và projection mới được cập nhật.
CREATE FUNCTION reject_history_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'immutable history' USING ERRCODE = '23514';
END $$;
DO $$
DECLARE table_name text;
BEGIN
    FOREACH table_name IN ARRAY ARRAY['messages','events','transaction_reviews','submissions'] LOOP
        EXECUTE format('CREATE TRIGGER immutable_history BEFORE UPDATE OR DELETE ON %I FOR EACH ROW EXECUTE FUNCTION reject_history_change()', table_name);
    END LOOP;
END $$;

-- Khóa liên bảng được kiểm tra lúc commit để có thể ghi message/event/result cùng transaction.
CREATE FUNCTION validate_transaction_state() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE tx_id uuid; t transactions%ROWTYPE; p transaction_processing%ROWTYPE; r transaction_results%ROWTYPE;
BEGIN
    IF TG_TABLE_NAME = 'transactions' THEN
        IF TG_OP = 'DELETE' THEN tx_id := OLD.id; ELSE tx_id := NEW.id; END IF;
    ELSE
        IF TG_OP = 'DELETE' THEN tx_id := OLD.transaction_id; ELSE tx_id := NEW.transaction_id; END IF;
    END IF;
    SELECT * INTO t FROM transactions WHERE id = tx_id;
    SELECT * INTO p FROM transaction_processing WHERE transaction_id = tx_id;
    SELECT * INTO r FROM transaction_results WHERE transaction_id = tx_id;
    IF t.id IS NULL OR p.transaction_id IS NULL OR r.transaction_id IS NULL THEN
        RAISE EXCEPTION 'transaction requires processing and result' USING ERRCODE = '23514';
    END IF;
    IF (t.transaction_type = 'REVERSAL' AND (r.business_outcome IS NOT NULL OR r.reversal_outcome IS NULL))
        OR (t.transaction_type <> 'REVERSAL' AND (r.business_outcome IS NULL OR r.reversal_outcome IS NOT NULL))
        OR ((t.transaction_type = 'CASH') <> (r.cash_outcome IS NOT NULL)) THEN
        RAISE EXCEPTION 'outcome does not match business type' USING ERRCODE = '23514';
    END IF;
    IF t.transaction_type = 'REVERSAL' AND NOT EXISTS (
        SELECT 1 FROM transactions original WHERE original.id=t.original_transaction_id
        AND original.transaction_type IN ('RETAIL','CASH') AND original.amount_minor=t.amount_minor
        AND original.terminal_id=t.terminal_id AND original.test_card_id=t.test_card_id) THEN
        RAISE EXCEPTION 'invalid original transaction' USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM terminals terminal WHERE terminal.id=t.terminal_id
        AND (t.transaction_type NOT IN ('RETAIL','CASH','MINI_STATEMENT')
            OR (t.transaction_type='RETAIL' AND terminal.terminal_type='POS')
            OR (t.transaction_type IN ('CASH','MINI_STATEMENT') AND terminal.terminal_type='ATM'))) THEN
        RAISE EXCEPTION 'invalid terminal type' USING ERRCODE = '23514';
    END IF;
    IF p.delivery_status IN ('ACCEPTED','FAILED_NOT_SENT') AND coalesce(r.business_outcome,r.reversal_outcome) <> 'NOT_EVALUATED'
        OR p.delivery_status IN ('SENDING','WAITING_RESPONSE','SENT_UNKNOWN','TIMED_OUT') AND coalesce(r.business_outcome,r.reversal_outcome) <> 'UNKNOWN' THEN
        RAISE EXCEPTION 'delivery and outcome mismatch' USING ERRCODE = '23514';
    END IF;
    IF p.delivery_status = 'RESPONSE_RECEIVED' AND (r.result_message_id IS NULL OR coalesce(r.business_outcome,r.reversal_outcome) = 'NOT_EVALUATED') THEN
        RAISE EXCEPTION 'response requires applied message' USING ERRCODE = '23514';
    END IF;
    IF r.result_message_id IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM messages m JOIN events e ON e.message_id=m.id
        WHERE m.id=r.result_message_id AND m.transaction_id=tx_id AND m.direction='INBOUND'
        AND m.parse_status='VALID' AND e.transaction_id=tx_id AND e.event_type='RESPONSE_APPLIED') THEN
        RAISE EXCEPTION 'result requires matching applied inbound' USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER transaction_state AFTER INSERT OR UPDATE OR DELETE ON transactions
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_transaction_state();
CREATE CONSTRAINT TRIGGER processing_state AFTER INSERT OR UPDATE OR DELETE ON transaction_processing
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_transaction_state();
CREATE CONSTRAINT TRIGGER result_state AFTER INSERT OR UPDATE OR DELETE ON transaction_results
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_transaction_state();

-- Không để event áp dụng sai nguồn chiếm khóa duy nhất của phản hồi hợp lệ.
CREATE FUNCTION validate_applied_response() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.event_type = 'RESPONSE_APPLIED' AND NOT EXISTS (
        SELECT 1 FROM messages m JOIN transaction_results r ON r.result_message_id=m.id
        WHERE m.id=NEW.message_id AND m.transaction_id=NEW.transaction_id
        AND r.transaction_id=NEW.transaction_id AND m.direction='INBOUND' AND m.parse_status='VALID') THEN
        RAISE EXCEPTION 'applied response source mismatch' USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER applied_response_source AFTER INSERT ON events
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_applied_response();
