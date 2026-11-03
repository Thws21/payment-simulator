-- Quan sát số dư phải có nguồn phản hồi đúng execution và đúng phiên bản kết nối.
-- Bản tin chưa ghép giữ execution_id NULL; event APPLIED là liên kết bền vững khi ghép muộn.
CREATE FUNCTION balance_observation_source_valid(p_execution uuid, p_message uuid, p_environment text)
RETURNS boolean LANGUAGE sql STABLE AS $$
    SELECT EXISTS (
        SELECT 1 FROM transaction_executions e
        JOIN messages m ON m.id = p_message AND m.environment = e.environment
            AND m.connection_version_id = e.connection_version_id
        WHERE e.id = p_execution AND e.environment = p_environment
            AND e.transaction_type = 'BALANCE_INQUIRY' AND e.business_outcome = 'APPROVED'
            AND m.direction = 'INBOUND' AND m.parse_status = 'VALID'
            AND (m.execution_id IS NULL OR m.execution_id = e.id)
            AND EXISTS (SELECT 1 FROM message_processing_events p
                WHERE p.message_id = m.id AND p.execution_id = e.id
                    AND p.environment = e.environment AND p.result = 'APPLIED')
    );
$$;

-- Dừng nâng cấp khi lịch sử chưa nhất quán; không sửa/xóa dữ liệu để vượt ràng buộc.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM balance_observations b
        WHERE NOT balance_observation_source_valid(b.execution_id, b.message_id, b.environment)) THEN
        RAISE EXCEPTION 'balance_observation_source: lịch sử số dư chưa có nguồn phản hồi hợp lệ'
            USING ERRCODE = '23514', CONSTRAINT = 'balance_observation_source';
    END IF;
END;
$$;

CREATE FUNCTION guard_balance_observation_source() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT balance_observation_source_valid(NEW.execution_id, NEW.message_id, NEW.environment) THEN
        RAISE EXCEPTION 'balance_observation_source: số dư cần phản hồi hợp lệ đã áp dụng cho đúng giao dịch'
            USING ERRCODE = '23514', CONSTRAINT = 'balance_observation_source';
    END IF;
    RETURN NEW;
END;
$$;

-- Lifecycle có thể ghi observation trước event APPLIED trong cùng transaction.
-- Chỉ đánh giá trạng thái cuối, lỗi ràng buộc rollback toàn bộ kết quả và journal.
CREATE CONSTRAINT TRIGGER balance_observation_source
    AFTER INSERT ON balance_observations DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION guard_balance_observation_source();
