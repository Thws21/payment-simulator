# Baseline workspace biệt lập

Nhánh codex/acq-clean-baseline được tạo bằng managed worktree của ứng dụng từ HEAD của D:/Cty, sau đó sao chép trạng thái payment-simulator đã rà soát. Workspace gốc được giữ nguyên. Không sao chép dependency, build output hoặc session key của prototype.

- Frontend: npm ci --offline, 14 test PASS hai lượt; production build PASS.
- Backend: mvn -o clean test và mvn -o test, 127 test mỗi lượt, không failure/error/skipped; PostgreSQL Testcontainers thật.
- Go TCP peer: go test -count=2 ./... PASS.
- Docker ban đầu chưa chạy; khởi động Docker Desktop rồi chạy lại toàn bộ backend thành công. Không sửa code để né test.

Chi tiết: evidence/isolated-baseline.json. Source và đặc tả được chốt bằng commit baseline trên nhánh mới. Chưa triển khai task nghiệp vụ mới; baseline không xác nhận tích hợp NAPAS/WAY4.
