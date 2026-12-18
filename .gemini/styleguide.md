# Hướng dẫn review cho Gemini Code Assist

Review bằng tiếng Việt, ngắn, ưu tiên lỗi thật. Luật dự án: AGENTS.md ở gốc repo (đọc trước).

Kiểm tra mỗi PR:
- PR có Issue, base SHA, file/hàm đổi, cách quay lui (mẫu .github/PULL_REQUEST_TEMPLATE/lane.md); có cập nhật changelog và docs/lane/handoffs/issue-N.md.
- Nền là HEAD nhánh chung (app: lane/integration, firmware: main); không nối chồng lên PR khác.
- Không sửa phần thuộc AI khác (docs/lane/OWNERSHIP.md) khi Issue không ghi rõ; AdasService.kt chỉ sửa đúng hàm đã nhận.
- Không có secret/token/mật khẩu/khoá ký (repo public).
- Kotlin: không chặn luồng camera bằng AI hay UI; khung hình phải còn mới; không tạo Bitmap/đối tượng lớn mỗi khung.
- Gói BLE đổi định dạng thì phải sửa cả đầu gửi (app) và đầu nhận (firmware) hoặc ghi rõ trong Issue.
