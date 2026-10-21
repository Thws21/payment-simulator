-- V7: Đổi tên bộ dữ liệu thành danh mục dùng chung cho các nghiệp vụ thanh toán.
-- Giữ nguyên UUID, PAN, số tài khoản và định danh giao tiếp; đổi reference đồng bộ với catalog.
-- Không sửa V6 đã áp dụng, request_snapshot, messages hoặc lịch sử giao dịch.
UPDATE merchants
SET code = replace(code, 'RETAIL-V1-', 'PAYMENT-V1-'), updated_at = now()
WHERE environment = 'MOCK' AND code LIKE 'RETAIL-V1-%';

UPDATE test_profiles
SET code = replace(code, 'RETAIL-V1-', 'PAYMENT-V1-'),
    display_name = replace(display_name, 'Nguồn thử Retail ', 'Thẻ thử nghiệm '),
    credential_ref = replace(credential_ref, 'mock-retail:v1:', 'mock-payment:v1:'),
    updated_at = now()
WHERE environment = 'MOCK' AND code LIKE 'RETAIL-V1-%';

UPDATE terminals
SET code = replace(code, 'RETAIL-V1-', 'PAYMENT-V1-'),
    defaults = CASE WHEN defaults->>'datasetCode' = 'RETAIL-V1'
        THEN jsonb_set(defaults, '{datasetCode}', '"PAYMENT-V1"'::jsonb)
        ELSE defaults END,
    updated_at = now()
WHERE environment = 'MOCK' AND code LIKE 'RETAIL-V1-%';

-- Tài khoản này vẫn thuộc quyết toán Merchant, không đổi thành tài khoản chủ thẻ.
UPDATE merchant_settlement_accounts
SET code = replace(code, 'RETAIL-V1-', 'PAYMENT-V1-'), updated_at = now()
WHERE environment = 'MOCK' AND code LIKE 'RETAIL-V1-%';
