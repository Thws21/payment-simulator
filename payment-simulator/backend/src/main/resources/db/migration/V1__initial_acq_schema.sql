-- V1: Cấu trúc dữ liệu ACQ Simulator, PostgreSQL 16 trở lên.
-- UUID do database tạo; thời gian lưu kèm múi giờ; tiền lưu theo đơn vị nhỏ nhất.
-- Chỉ lưu dữ liệu thử. JSON và bản tin phải được backend loại bỏ dữ liệu bí mật trước khi ghi.

CREATE TABLE app_users (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    username varchar(100) NOT NULL UNIQUE,
    password_hash text NOT NULL,
    role varchar(20) NOT NULL CHECK (role IN ('ADMIN','TESTER')),
    active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE currencies (
    code varchar(3) PRIMARY KEY CHECK (code ~ '^[A-Z]{3}$'),
    minor_units smallint NOT NULL CHECK (minor_units BETWEEN 0 AND 4)
);
INSERT INTO currencies(code, minor_units) VALUES ('VND',0);

-- Môi trường là một phần của các khóa ngoại, ngăn trộn hồ sơ MOCK và WAY4.
CREATE TABLE test_profiles (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    environment varchar(10) NOT NULL CHECK (environment IN ('MOCK','WAY4')),
    code varchar(80) NOT NULL,
    display_name varchar(200) NOT NULL,
    masked_identifier varchar(100) NOT NULL,
    credential_ref text NOT NULL,
    active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (environment, code),
    UNIQUE (id, environment)
);

CREATE TABLE merchants (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    environment varchar(10) NOT NULL CHECK (environment IN ('MOCK','WAY4')),
    code varchar(80) NOT NULL,
    communication_code varchar(100) NOT NULL,
    name varchar(200) NOT NULL,
    active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (environment, code),
    UNIQUE (environment, communication_code),
    UNIQUE (id, environment)
);

CREATE TABLE terminals (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    environment varchar(10) NOT NULL CHECK (environment IN ('MOCK','WAY4')),
    code varchar(80) NOT NULL,
    communication_code varchar(100) NOT NULL,
    terminal_type varchar(10) NOT NULL CHECK (terminal_type IN ('POS','ATM')),
    merchant_id uuid,
    operator_name varchar(200),
    name varchar(200) NOT NULL,
    defaults jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(defaults) = 'object'),
    active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (merchant_id, environment) REFERENCES merchants(id, environment),
    CHECK ((terminal_type = 'POS' AND merchant_id IS NOT NULL)
        OR (terminal_type = 'ATM' AND merchant_id IS NULL AND operator_name IS NOT NULL)),
    UNIQUE (environment, code),
    UNIQUE (environment, communication_code),
    UNIQUE (id, environment, terminal_type)
);

-- Thông tin tên/trạng thái có thể sửa; các phiên bản cấu hình bên dưới là bất biến.
CREATE TABLE connection_profiles (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    environment varchar(10) NOT NULL CHECK (environment IN ('MOCK','WAY4')),
    code varchar(80) NOT NULL,
    name varchar(200) NOT NULL,
    active boolean NOT NULL DEFAULT true,
    UNIQUE (environment, code),
    UNIQUE (id, environment)
);

CREATE TABLE connection_versions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    profile_id uuid NOT NULL,
    environment varchar(10) NOT NULL,
    version_no integer NOT NULL CHECK (version_no > 0),
    settings jsonb NOT NULL CHECK (jsonb_typeof(settings) = 'object'),
    secret_ref text,
    created_by uuid NOT NULL REFERENCES app_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (profile_id, environment) REFERENCES connection_profiles(id, environment),
    UNIQUE (profile_id, version_no),
    UNIQUE (id, environment)
);

CREATE TABLE message_template_versions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    environment varchar(10) NOT NULL CHECK (environment IN ('MOCK','WAY4')),
    code varchar(80) NOT NULL,
    version_no integer NOT NULL CHECK (version_no > 0),
    transaction_type varchar(20) NOT NULL
        CHECK (transaction_type IN ('RETAIL','CASH','BALANCE_INQUIRY','REVERSAL')),
    definition jsonb NOT NULL CHECK (jsonb_typeof(definition) = 'object'),
    source_reference text NOT NULL,
    created_by uuid NOT NULL REFERENCES app_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (environment, code, version_no),
    UNIQUE (id, environment, transaction_type)
);

CREATE TABLE reversal_policy_versions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    environment varchar(10) NOT NULL CHECK (environment IN ('MOCK','WAY4')),
    code varchar(80) NOT NULL,
    version_no integer NOT NULL CHECK (version_no > 0),
    rules jsonb NOT NULL CHECK (jsonb_typeof(rules) = 'object'),
    source_reference text NOT NULL,
    created_by uuid NOT NULL REFERENCES app_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (environment, code, version_no),
    UNIQUE (id, environment)
);

CREATE TABLE transaction_executions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    environment varchar(10) NOT NULL CHECK (environment IN ('MOCK','WAY4')),
    transaction_type varchar(20) NOT NULL
        CHECK (transaction_type IN ('RETAIL','CASH','BALANCE_INQUIRY','REVERSAL')),
    requested_by uuid NOT NULL REFERENCES app_users(id),
    idempotency_key varchar(128) NOT NULL CHECK (length(trim(idempotency_key)) > 0),
    request_hash varchar(64) NOT NULL CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    original_execution_id uuid REFERENCES transaction_executions(id),
    reversal_reason text,
    reversal_policy_version_id uuid,
    source_profile_id uuid NOT NULL,
    terminal_id uuid NOT NULL,
    terminal_type varchar(10) NOT NULL CHECK (terminal_type IN ('POS','ATM')),
    connection_version_id uuid NOT NULL,
    message_template_version_id uuid NOT NULL,
    amount_minor bigint,
    currency varchar(3) NOT NULL REFERENCES currencies(code),
    source_input_method varchar(20) NOT NULL DEFAULT 'MANUAL'
        CHECK (source_input_method = 'MANUAL'),
    request_snapshot jsonb NOT NULL CHECK (jsonb_typeof(request_snapshot) = 'object'),
    note text,
    delivery_status varchar(30) NOT NULL DEFAULT 'ACCEPTED'
        CHECK (delivery_status IN ('ACCEPTED','SENDING','WAITING_RESPONSE',
            'FAILED_NOT_SENT','SENT_UNKNOWN','TIMED_OUT','RESPONSE_RECEIVED')),
    business_outcome varchar(20)
        CHECK (business_outcome IN ('NOT_EVALUATED','UNKNOWN','APPROVED','DECLINED')),
    reversal_outcome varchar(20)
        CHECK (reversal_outcome IN ('NOT_EVALUATED','UNKNOWN','ACKNOWLEDGED','REJECTED')),
    cash_outcome varchar(20)
        CHECK (cash_outcome IN ('NOT_ATTEMPTED','FULL_DISPENSED','NOT_DISPENSED')),
    review_status varchar(20) NOT NULL DEFAULT 'NONE'
        CHECK (review_status IN ('NONE','REQUIRED','RESOLVED')),
    response_code varchar(100),
    correlation_data jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(correlation_data) = 'object'),
    accepted_at timestamptz NOT NULL DEFAULT now(),
    send_started_at timestamptz,
    response_deadline_at timestamptz,
    timed_out_at timestamptz,
    response_received_at timestamptz,
    response_processed_at timestamptz,
    late_response_received_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 0 CHECK (version >= 0),
    FOREIGN KEY (source_profile_id, environment) REFERENCES test_profiles(id, environment),
    FOREIGN KEY (terminal_id, environment, terminal_type) REFERENCES terminals(id, environment, terminal_type),
    FOREIGN KEY (connection_version_id, environment) REFERENCES connection_versions(id, environment),
    FOREIGN KEY (message_template_version_id, environment, transaction_type)
        REFERENCES message_template_versions(id, environment, transaction_type),
    FOREIGN KEY (reversal_policy_version_id, environment)
        REFERENCES reversal_policy_versions(id, environment),
    UNIQUE (requested_by, idempotency_key),
    UNIQUE (id, environment),
    -- Một execution Reversal cho một giao dịch gốc trong MVP; NULL của giao dịch gốc không xung đột.
    UNIQUE (original_execution_id),
    CHECK (original_execution_id IS NULL OR original_execution_id <> id),
    CHECK ((transaction_type = 'REVERSAL' AND original_execution_id IS NOT NULL
                AND reversal_reason IS NOT NULL AND length(trim(reversal_reason)) > 0
                AND reversal_policy_version_id IS NOT NULL
                AND reversal_outcome IS NOT NULL AND business_outcome IS NULL)
        OR (transaction_type <> 'REVERSAL' AND original_execution_id IS NULL
                AND reversal_reason IS NULL AND reversal_policy_version_id IS NULL
                AND reversal_outcome IS NULL AND business_outcome IS NOT NULL)),
    CHECK ((transaction_type = 'CASH' AND cash_outcome IS NOT NULL)
        OR (transaction_type <> 'CASH' AND cash_outcome IS NULL)),
    CHECK ((transaction_type IN ('RETAIL','CASH') AND amount_minor IS NOT NULL AND amount_minor > 0)
        OR (transaction_type = 'BALANCE_INQUIRY' AND amount_minor IS NULL)
        OR (transaction_type = 'REVERSAL' AND (amount_minor IS NULL OR amount_minor > 0))),
    CHECK (transaction_type <> 'RETAIL' OR terminal_type = 'POS'),
    CHECK (transaction_type <> 'CASH' OR terminal_type = 'ATM'),
    CHECK (cash_outcome IS NULL OR cash_outcome = 'NOT_ATTEMPTED' OR business_outcome = 'APPROVED'),
    CHECK (delivery_status NOT IN ('ACCEPTED','FAILED_NOT_SENT')
        OR coalesce(business_outcome, reversal_outcome) = 'NOT_EVALUATED'),
    CHECK (delivery_status NOT IN ('SENDING','WAITING_RESPONSE','SENT_UNKNOWN','TIMED_OUT')
        OR coalesce(business_outcome, reversal_outcome) = 'UNKNOWN'),
    CHECK (delivery_status <> 'RESPONSE_RECEIVED'
        OR (response_received_at IS NOT NULL AND response_processed_at IS NOT NULL
            AND coalesce(business_outcome, reversal_outcome) <> 'NOT_EVALUATED')),
    CHECK (delivery_status <> 'TIMED_OUT' OR timed_out_at IS NOT NULL),
    CHECK (delivery_status NOT IN ('SENDING','WAITING_RESPONSE','SENT_UNKNOWN','TIMED_OUT')
        OR (send_started_at IS NOT NULL AND response_deadline_at IS NOT NULL)),
    CHECK (response_deadline_at IS NULL OR
        (send_started_at IS NOT NULL AND response_deadline_at >= send_started_at)),
    CHECK (late_response_received_at IS NULL OR
        (timed_out_at IS NOT NULL AND response_deadline_at IS NOT NULL
            AND late_response_received_at > response_deadline_at))
);

CREATE INDEX ix_execution_history ON transaction_executions(environment, accepted_at DESC, id);
CREATE INDEX ix_execution_terminal ON transaction_executions(terminal_id, accepted_at DESC);
CREATE INDEX ix_execution_requester ON transaction_executions(requested_by, accepted_at DESC);
CREATE INDEX ix_execution_source ON transaction_executions(source_profile_id);
CREATE INDEX ix_execution_deadline ON transaction_executions(response_deadline_at)
    WHERE delivery_status IN ('SENDING','WAITING_RESPONSE','SENT_UNKNOWN');
CREATE INDEX ix_execution_review ON transaction_executions(environment, accepted_at)
    WHERE review_status = 'REQUIRED';
CREATE INDEX ix_execution_correlation ON transaction_executions USING gin(correlation_data);

-- Lưu các tham chiếu để tra cứu; không coi một STAN riêng lẻ là duy nhất.
CREATE TABLE execution_references (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    execution_id uuid NOT NULL REFERENCES transaction_executions(id),
    reference_type varchar(60) NOT NULL,
    reference_value varchar(200) NOT NULL,
    UNIQUE (execution_id, reference_type, reference_value)
);
CREATE INDEX ix_reference_lookup ON execution_references(reference_type, reference_value);

-- Mỗi lần gửi có dấu vết riêng. MVP giới hạn một lần, chưa bật retry tự động.
CREATE TABLE send_attempts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    execution_id uuid NOT NULL UNIQUE REFERENCES transaction_executions(id),
    started_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz,
    result varchar(30) NOT NULL DEFAULT 'STARTED'
        CHECK (result IN ('STARTED','WRITE_COMPLETED','FAILED_NOT_SENT','SENT_UNKNOWN')),
    bytes_written bigint CHECK (bytes_written >= 0),
    error_code varchar(100),
    error_summary text,
    CHECK (finished_at IS NULL OR finished_at >= started_at)
);

-- execution_id có thể NULL: vẫn lưu được phản hồi chưa ghép và bản tin hỏng.
-- Không lưu raw frame: chỉ lưu bản tin đã loại bỏ dữ liệu xác thực nhạy cảm.
CREATE TABLE messages (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    environment varchar(10) NOT NULL,
    connection_version_id uuid NOT NULL,
    execution_id uuid,
    direction varchar(10) NOT NULL CHECK (direction IN ('OUTBOUND','INBOUND')),
    recorded_at timestamptz NOT NULL DEFAULT now(),
    received_at timestamptz,
    redacted_fields jsonb NOT NULL CHECK (jsonb_typeof(redacted_fields) = 'object'),
    redaction_version varchar(40) NOT NULL,
    parse_status varchar(20) NOT NULL CHECK (parse_status IN ('VALID','INVALID','UNKNOWN')),
    parse_error text,
    FOREIGN KEY (connection_version_id, environment) REFERENCES connection_versions(id, environment),
    FOREIGN KEY (execution_id, environment) REFERENCES transaction_executions(id, environment),
    UNIQUE (id, environment),
    CHECK (direction <> 'OUTBOUND' OR execution_id IS NOT NULL),
    CHECK (direction <> 'INBOUND' OR received_at IS NOT NULL)
);
CREATE INDEX ix_message_execution ON messages(execution_id, recorded_at);
CREATE INDEX ix_message_received ON messages(environment, received_at DESC) WHERE direction = 'INBOUND';

-- Kết quả xử lý bản tin được ghi nối tiếp; không sửa bản tin cũ khi ghép muộn.
CREATE TABLE message_processing_events (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    message_id uuid NOT NULL,
    environment varchar(10) NOT NULL,
    execution_id uuid,
    result varchar(20) NOT NULL CHECK (result IN
        ('UNMATCHED','MATCHED','APPLIED','DUPLICATE','CONFLICT','INVALID')),
    related_message_id uuid,
    detail jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(detail) = 'object'),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (message_id, environment) REFERENCES messages(id, environment),
    FOREIGN KEY (related_message_id, environment) REFERENCES messages(id, environment),
    FOREIGN KEY (execution_id, environment) REFERENCES transaction_executions(id, environment),
    CHECK (result NOT IN ('MATCHED','APPLIED','DUPLICATE','CONFLICT') OR execution_id IS NOT NULL)
);
-- Một bản tin chỉ được áp dụng tác dụng nghiệp vụ một lần.
CREATE UNIQUE INDEX uq_message_applied ON message_processing_events(message_id) WHERE result = 'APPLIED';
CREATE INDEX ix_processing_message ON message_processing_events(message_id, id);
CREATE INDEX ix_processing_execution ON message_processing_events(execution_id, id);

CREATE TABLE transaction_events (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    execution_id uuid NOT NULL REFERENCES transaction_executions(id),
    event_type varchar(80) NOT NULL,
    actor_id uuid REFERENCES app_users(id),
    occurred_at timestamptz NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    details jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(details) = 'object')
);
CREATE INDEX ix_event_timeline ON transaction_events(execution_id, id);

-- Số dư là quan sát tại một phản hồi, không phải tài khoản/sổ cái trong ACQ.
CREATE TABLE balance_observations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    execution_id uuid NOT NULL,
    message_id uuid NOT NULL,
    environment varchar(10) NOT NULL,
    balance_type varchar(80) NOT NULL,
    currency varchar(3) NOT NULL REFERENCES currencies(code),
    amount_minor bigint NOT NULL,
    observed_at timestamptz NOT NULL,
    FOREIGN KEY (execution_id, environment) REFERENCES transaction_executions(id, environment),
    FOREIGN KEY (message_id, environment) REFERENCES messages(id, environment),
    UNIQUE (message_id, balance_type, currency)
);

CREATE TABLE test_case_versions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code varchar(80) NOT NULL,
    version_no integer NOT NULL CHECK (version_no > 0),
    title varchar(200) NOT NULL,
    transaction_type varchar(20) NOT NULL CHECK (transaction_type IN
        ('RETAIL','CASH','BALANCE_INQUIRY','REVERSAL')),
    input_definition jsonb NOT NULL CHECK (jsonb_typeof(input_definition) = 'object'),
    expected_result jsonb NOT NULL CHECK (jsonb_typeof(expected_result) = 'object'),
    created_by uuid NOT NULL REFERENCES app_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (code, version_no)
);

CREATE TABLE test_runs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_version_id uuid NOT NULL REFERENCES test_case_versions(id),
    environment varchar(10) NOT NULL CHECK (environment IN ('MOCK','WAY4')),
    requested_by uuid NOT NULL REFERENCES app_users(id),
    execution_id uuid,
    input_snapshot jsonb NOT NULL CHECK (jsonb_typeof(input_snapshot) = 'object'),
    expected_snapshot jsonb NOT NULL CHECK (jsonb_typeof(expected_snapshot) = 'object'),
    local_validation_result jsonb,
    observation_deadline_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (execution_id, environment) REFERENCES transaction_executions(id, environment),
    CHECK (observation_deadline_at >= created_at)
);

CREATE TABLE test_evaluations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    test_run_id uuid NOT NULL REFERENCES test_runs(id),
    revision integer NOT NULL CHECK (revision > 0),
    verdict varchar(20) NOT NULL CHECK (verdict IN ('PASS','FAIL','INCONCLUSIVE')),
    evidence jsonb NOT NULL CHECK (jsonb_typeof(evidence) = 'object'),
    evaluated_by uuid REFERENCES app_users(id),
    evaluated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (test_run_id, revision)
);

CREATE TABLE admin_audit_events (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_id uuid REFERENCES app_users(id),
    entity_type varchar(80) NOT NULL,
    entity_id uuid,
    action varchar(80) NOT NULL,
    redacted_changes jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(redacted_changes) = 'object'),
    created_at timestamptz NOT NULL DEFAULT now()
);

-- Bảo vệ cấu hình có phiên bản và lịch sử: chỉ thêm, không sửa/xóa.
CREATE FUNCTION reject_history_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Bảng % chỉ cho phép thêm bản ghi', TG_TABLE_NAME;
END;
$$;

DO $$
DECLARE table_name text;
BEGIN
    FOREACH table_name IN ARRAY ARRAY[
        'connection_versions','message_template_versions','reversal_policy_versions',
        'messages','message_processing_events','transaction_events',
        'balance_observations','execution_references','test_case_versions',
        'test_evaluations','admin_audit_events','currencies'
    ] LOOP
        EXECUTE format('CREATE TRIGGER protect_history BEFORE UPDATE OR DELETE ON %I
            FOR EACH ROW EXECUTE FUNCTION reject_history_change()', table_name);
    END LOOP;
END;
$$;

CREATE TRIGGER prevent_execution_delete BEFORE DELETE ON transaction_executions
    FOR EACH ROW EXECUTE FUNCTION reject_history_change();

-- Giữ snapshot bất biến, kiểm tra Reversal toàn phần và kết quả trả tiền.
CREATE FUNCTION guard_execution() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    original transaction_executions%ROWTYPE;
    mutable_columns text[] := ARRAY[
        'delivery_status','business_outcome','reversal_outcome','cash_outcome',
        'review_status','response_code','correlation_data','send_started_at',
        'response_deadline_at','timed_out_at','response_received_at','response_processed_at',
        'late_response_received_at','updated_at','version'
    ];
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.delivery_status <> 'ACCEPTED'
           OR coalesce(NEW.business_outcome, NEW.reversal_outcome) <> 'NOT_EVALUATED'
           OR (NEW.cash_outcome IS NOT NULL AND NEW.cash_outcome <> 'NOT_ATTEMPTED') THEN
            RAISE EXCEPTION 'Execution mới phải bắt đầu ở trạng thái chưa gửi';
        END IF;
        IF NEW.transaction_type = 'REVERSAL' THEN
            SELECT * INTO original FROM transaction_executions
                WHERE id = NEW.original_execution_id FOR UPDATE;
            IF NOT FOUND THEN
                RAISE EXCEPTION 'Không tìm thấy giao dịch gốc';
            END IF;
            IF original.transaction_type = 'REVERSAL' THEN
                RAISE EXCEPTION 'Không cho phép đảo một Reversal';
            END IF;
            IF original.delivery_status IN ('ACCEPTED','FAILED_NOT_SENT') THEN
                RAISE EXCEPTION 'Không đảo giao dịch chưa gửi';
            END IF;
            IF ROW(NEW.environment,NEW.source_profile_id,NEW.terminal_id,
                   NEW.connection_version_id,NEW.amount_minor,NEW.currency)
                IS DISTINCT FROM ROW(original.environment,original.source_profile_id,
                   original.terminal_id,original.connection_version_id,
                   original.amount_minor,original.currency) THEN
                RAISE EXCEPTION 'Reversal phải giữ môi trường, nguồn, terminal, kết nối và số tiền gốc';
            END IF;
        END IF;
    ELSE
        IF (to_jsonb(NEW) - mutable_columns) IS DISTINCT FROM (to_jsonb(OLD) - mutable_columns) THEN
            RAISE EXCEPTION 'Không sửa dữ liệu yêu cầu hoặc snapshot đã lưu';
        END IF;
        IF OLD.timed_out_at IS NOT NULL AND NEW.timed_out_at IS DISTINCT FROM OLD.timed_out_at THEN
            RAISE EXCEPTION 'Không xóa hoặc thay dấu vết timeout';
        END IF;
        IF OLD.send_started_at IS NOT NULL AND NEW.send_started_at IS DISTINCT FROM OLD.send_started_at THEN
            RAISE EXCEPTION 'Không thay thời điểm bắt đầu gửi';
        END IF;
        IF OLD.response_deadline_at IS NOT NULL AND NEW.response_deadline_at IS DISTINCT FROM OLD.response_deadline_at THEN
            RAISE EXCEPTION 'Không thay deadline của lần gửi';
        END IF;
        IF NEW.cash_outcome IS DISTINCT FROM OLD.cash_outcome THEN
            IF OLD.cash_outcome IS DISTINCT FROM 'NOT_ATTEMPTED'
                OR NEW.cash_outcome NOT IN ('FULL_DISPENSED','NOT_DISPENSED')
                OR NEW.business_outcome IS DISTINCT FROM 'APPROVED'
                OR NEW.delivery_status <> 'RESPONSE_RECEIVED'
                OR NEW.review_status <> 'NONE'
                OR NEW.timed_out_at IS NOT NULL
                OR NEW.late_response_received_at IS NOT NULL
                OR NEW.response_deadline_at IS NULL
                OR NEW.response_received_at > NEW.response_deadline_at
                OR EXISTS (SELECT 1 FROM transaction_executions WHERE original_execution_id = NEW.id) THEN
                RAISE EXCEPTION 'Không được thay kết quả trả tiền trong tình huống này';
            END IF;
        END IF;
        NEW.version := OLD.version + 1;
        NEW.updated_at := now();
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER validate_execution BEFORE INSERT OR UPDATE ON transaction_executions
    FOR EACH ROW EXECUTE FUNCTION guard_execution();

COMMENT ON TABLE transaction_executions IS 'Mỗi bản ghi là một lần thực thi; Reversal tham chiếu trực tiếp giao dịch gốc.';
COMMENT ON COLUMN transaction_executions.amount_minor IS 'Số tiền theo đơn vị nhỏ nhất; VND có minor_units=0. Balance dùng NULL, không dùng 0 giả.';
COMMENT ON COLUMN transaction_executions.request_hash IS 'SHA-256 của yêu cầu chuẩn hóa, dùng so sánh khi nhận lại khóa chống trùng.';
COMMENT ON COLUMN test_profiles.credential_ref IS 'Tham chiếu có phiên bản tới dữ liệu thử bảo vệ bên ngoài; không lưu PIN/khóa ở đây.';
COMMENT ON TABLE messages IS 'Bản tin đã loại bỏ dữ liệu bí mật; không chứa raw frame hoặc PIN block.';
COMMENT ON TABLE balance_observations IS 'Số dư từ một phản hồi hợp lệ; không phải sổ cái.';
