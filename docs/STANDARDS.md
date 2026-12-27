# Tiêu chuẩn mã nguồn Job Portal

Tài liệu này quy định cách viết và review mã nguồn trong repo Job Portal cho cả AI agent lẫn người phát triển.

## 1. Tiêu chuẩn "mã nguồn tốt"
- Thẳng thắn, đọc hiểu ngay, giữ lượng code mới ở mức tối thiểu.
- Chỉ tách lớp, interface hoặc helper/abstraction khi có từ 2 chỗ dùng thật hoặc có khác biệt hành vi rõ ràng (ví dụ `EmailSender` với `BrevoEmailSender` và `NoOpLogEmailSender`).
- Bám sát cấu trúc tầng và quy ước sẵn có của repo thay vì tự đặt mẫu mới.

## 2. Điều tôi thích
- **Comment đúng chỗ:** Viết comment ngắn 1 dòng bằng tiếng Việt để giải thích lý do ("tại sao" — thứ tự khóa DB, chiến lược cache, phòng thủ bảo mật, giới hạn kỹ thuật), không diễn giải lại việc code đã tự thể hiện.
- **Backend (Spring Boot / Java 17):**
  - Dùng Java `record` cho DTO.
  - Dùng constructor injection.
  - Dùng domain exception (`400`/`403`/`404`/`409`) ánh xạ sang RFC 7807 `ProblemDetail` thay cho `RuntimeException` chung.
- **Dữ liệu và bảo mật đúng gốc:**
  - Mọi thay đổi schema đi qua migration Flyway mới.
  - Xử lý thao tác ghi nhạy cảm đúng ở tầng DB/service: SQL atomic cho bộ đếm, ghi `application_status_history` và `outbox_events` trong cùng `@Transactional`.
  - Kiểm tra quyền sở hữu tài nguyên (chống BOLA/IDOR) ở tầng service.
  - Fail-closed khi thiếu cấu hình bảo mật (ví dụ thiếu `JWT_SECRET`).
- **Frontend (React / Tailwind):**
  - Giữ component gọn, mỗi component tập trung một việc.
  - Tận dụng thư viện đã cài sẵn trong `package.json`.
  - Giao diện phẳng, hạn chế lạm dụng gradient, tránh viền mỏng chỉ ở một cạnh.
  - Hỗ trợ đầy đủ cả dark mode và light mode.

## 3. Điều tôi không chấp nhận
- **Code thừa hoặc vượt phạm vi:**
  - Viết wrapper, config hoặc option sẵn "để dùng sau".
  - Cài thêm dependency chỉ để phục vụ vài dòng logic.
  - Tiện tay sửa tính năng hoặc file ngoài phạm vi công việc hiện tại.
- **Thỏa hiệp bảo mật và dữ liệu:**
  - Bỏ qua kiểm tra quyền sở hữu tài nguyên (BOLA/IDOR).
  - Để lộ stack trace, secret hoặc API key ra response hay log.
  - Sửa trực tiếp file Flyway migration đã áp dụng.
- **Che giấu lỗi hoặc hạ chuẩn kiểm tra:**
  - `throw new RuntimeException(...)` chung chung cho lỗi nghiệp vụ.
  - `catch` trống hoặc nuốt lỗi mà không xử lý.
  - Xóa/skip test hoặc thêm `@SuppressWarnings` / `eslint-disable` để ép xanh CI.
- **Rác và emoji trong mã nguồn hay log:**
  - Để lại `System.out.println`, code comment-out hoặc file/dữ liệu mẫu thừa từ khóa học.
  - Dùng emoji trong mã nguồn, câu lệnh in hoặc logging.
- **Vá lỗi đoán mò:** Sửa triệu chứng khi chưa xác định và chứng minh nguyên nhân gốc rễ bằng bằng chứng cụ thể.

## 4. Kiểm thử & quy tắc với code cũ
- **Phạm vi áp dụng:** Chỉ áp các tiêu chuẩn này cho code mới và vùng đang sửa; giữ diff tối thiểu, không refactor lan sang code cũ không liên quan trong cùng file.
- **Backend:** Logic mới có rẽ nhánh, bảo mật, transaction/đồng thời hoặc sửa lỗi đều phải có test tương ứng và pass `mvnw test`.
- **Frontend:** Giữ sạch `npm run lint` và `npm run build` (không phát sinh lỗi hoặc warning mới trên file đụng tới); không tự ý cài thêm framework test mới.
