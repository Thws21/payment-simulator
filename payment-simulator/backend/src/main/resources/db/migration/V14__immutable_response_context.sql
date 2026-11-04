-- Bảo vệ kết quả đã áp dụng để observation APPLIED không đổi ý nghĩa về sau.
CREATE FUNCTION guard_applied_response_context() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.send_started_at IS NOT NULL AND NEW.correlation_data IS DISTINCT FROM OLD.correlation_data THEN
        RAISE EXCEPTION 'Không thay context đối chiếu sau khi bắt đầu gửi'
            USING ERRCODE = '23514', CONSTRAINT = 'immutable_correlation_context';
    END IF;
    IF OLD.response_received_at IS NOT NULL OR EXISTS (
        SELECT 1 FROM message_processing_events p WHERE p.execution_id=OLD.id AND p.result='APPLIED'
    ) THEN
        IF ROW(NEW.delivery_status,NEW.business_outcome,NEW.reversal_outcome,NEW.response_code,
               NEW.response_received_at,NEW.response_processed_at,NEW.late_response_received_at)
            IS DISTINCT FROM
           ROW(OLD.delivery_status,OLD.business_outcome,OLD.reversal_outcome,OLD.response_code,
               OLD.response_received_at,OLD.response_processed_at,OLD.late_response_received_at) THEN
            RAISE EXCEPTION 'Không thay kết quả phản hồi đã áp dụng'
                USING ERRCODE = '23514', CONSTRAINT = 'immutable_applied_response';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER immutable_response_context BEFORE UPDATE ON transaction_executions
    FOR EACH ROW EXECUTE FUNCTION guard_applied_response_context();
