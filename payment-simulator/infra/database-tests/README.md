# Kiểm tra schema PostgreSQL

Chạy từ thư mục này:

```powershell
npm install
npm test
```

Dùng PGlite 0.5.8 để chạy PostgreSQL nhúng trong bộ nhớ, tạo database mới mỗi lần. Không đọc biến môi trường kết nối, không dùng database server hoặc dữ liệu thật. Migration được đọc trực tiếp từ backend/src/main/resources/db/migration/V1__initial_acq_schema.sql. Kết quả ghi vào docs/database-validation.json.

Các fixture đều là dữ liệu thử; password_hash mẫu không dùng đăng nhập. Bộ kiểm tra tập trung vào ràng buộc database, không thay thế kiểm tra tích hợp PostgreSQL server, race nhiều kết nối, backend hoặc WAY4.
