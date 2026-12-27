# Checklist Review

- [ ] Đánh dấu (flag) bất kỳ đoạn code, endpoint, bảng dữ liệu, cấu hình hoặc hành vi nào không được mô tả trong [spec.md](./spec.md).
- [ ] Đánh dấu (flag) bất kỳ đoạn code nào vi phạm quy chuẩn trong [STANDARDS.md](./STANDARDS.md).
- [ ] Kiểm tra phân quyền route trong `PathConfig.java` / `JobPortalSecurityConfig.java` và quyền sở hữu tài nguyên (chống BOLA/IDOR) ở tầng service.
- [ ] Kiểm tra thay đổi schema đi kèm migration Flyway mới (không sửa lại migration đã áp dụng) và khớp với JPA entity.
- [ ] Kiểm tra tính toàn vẹn transaction: ghi `application_status_history` và `outbox_events` cùng transaction nghiệp vụ; cập nhật `applications_count` bằng SQL atomic và giữ đúng thứ tự khóa.
- [ ] Kiểm tra lỗi trả về tuân theo RFC 7807 `ProblemDetail` (có field `message`, không lộ stack trace/lỗi DB) và không phá vỡ rate limit ở `RateLimitFilter.java`.
- [ ] Kiểm tra không commit secret, không ghi API key/mật khẩu ra log và không dùng emoji trong code hoặc log.
- [ ] Kiểm tra thay đổi có test tương ứng cho Backend (`mvnw test`) và lint/build sạch cho Frontend (`npm run lint; npm run build`).
