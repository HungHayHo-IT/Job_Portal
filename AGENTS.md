# Hướng dẫn làm việc với tài liệu và mã nguồn

## Quy tắc đọc tài liệu
1. Đọc [docs/spec.md](docs/spec.md) đầu tiên trước khi bắt đầu bất kỳ công việc nào. Đây là tài liệu chuẩn duy nhất mô tả trạng thái hiện tại của sản phẩm.
2. Đọc [docs/STANDARDS.md](docs/STANDARDS.md) để nắm tiêu chuẩn viết mã nguồn, những mẫu ưu tiên dùng và các ranh giới không chấp nhận trong repo.
3. Mỗi thay đổi có một thư mục riêng theo dạng `docs/changes/<tên-branch>/` chứa `intent.md` và `plan.md` của riêng nó (có thể kèm `todo.md` nếu cần theo dõi tác vụ chi tiết).
4. Chỉ đọc thư mục `docs/changes/<tên-branch>/` của thay đổi hiện tại. Không đọc các thư mục thay đổi khác hoặc đã lưu trữ trong `docs/changes/` (ví dụ `docs/changes/mvp/`) trừ khi người dùng yêu cầu trực tiếp.
5. Đọc [docs/REVIEW.md](docs/REVIEW.md) trước khi kết thúc hoặc review thay đổi.

## Quy ước cập nhật tài liệu
- Khi bắt đầu một thay đổi mới, tạo `docs/changes/<tên-branch>/intent.md` và `docs/changes/<tên-branch>/plan.md`.
- Khi thay đổi làm thay đổi hành vi, API, schema dữ liệu, bảo mật hoặc hạ tầng của sản phẩm, cập nhật `docs/spec.md` để khớp với trạng thái code sau thay đổi.

## Lệnh kiểm tra nhanh
- Kiểm tra đầy đủ (fail-fast: `gitleaks`, format/lint/Checkstyle/complexity <= 15, compile/build, unit + integration tests, JaCoCo >= 80%): `npm run check`
- Kiểm tra nhanh (bỏ qua `@Tag("integration")`): `npm run check:quick`
- Tự động format toàn repo (Spotless + Prettier): `npm run format`

## Hooks đang bật
- `lefthook.yml` (pre-commit): chạy `gitleaks protect --staged`, tự động format & stage lại file staged, chạy lint và compile/build (bỏ qua tests).
- `.agents/hooks.json`:
  - `Stop` (`.agents/hooks/stop-check-quick.mjs`): tự động chạy `npm run check:quick` khi kết thúc lượt và trả lỗi ngược lại tối đa 1 lần để tránh lặp vô hạn.
  - `PreToolUse` (`.agents/hooks/block-env-edit.mjs`): chặn mọi thao tác ghi/sửa file `.env` (trừ `.env.example`, vẫn cho phép đọc).
