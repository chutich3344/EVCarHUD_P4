# Bàn giao — gửi hình LANE sang box EVLauncher
AI đang giữ: Claude · Nhánh: `lane/claude-ai-box-228` (nền đúng bản 0.1.228, 4bc100b) · Cập nhật: 24/12

## 1. Đã làm
- `box/BoxLink.kt`, `box/BoxFeed.kt`, công tắc và mã ghép trong Cài đặt › HUD & kết nối; nối vào `AdasService`, `Overlay.forBox`.

## 2. Đang dở
- Chưa thử thật: điện thoại, box, xe, độ nóng khi vừa chạy AI vừa gửi hình.

## 3. Bước tiếp theo (AI nhận tiếp làm theo thứ tự)
1. Anh Kevin thử với nguồn camera điện thoại trước, điện thoại và box chung Wi-Fi của xe.
2. Thử với 70mai: camera có Wi-Fi riêng nên điện thoại phải giữ hai mạng cùng lúc; máy không cho thì cho điện thoại phát hotspot và box vào hotspot đó.
3. Chờ #39 (và #36) vào `lane/integration`, rồi đổi nền PR sang `lane/integration`. Nhánh `lane/claude-ai-box` là bản cùng nội dung trên nền `tiem/viec-7-mxsn1jzz`.

## 4. Cách build / test
- Build: workflow “Build app Lan (openpilot)” chạy tay trên nhánh này.
- Test thuần JVM: `box/BoxWordsTest`. Log cần đọc: `BOX da noi`, `BOX ngat`.

## 5. Rủi ro / chú ý
- Đổi gói tin trong `BoxLink.kt` thì phải đổi `LaneLink.java` của EVLauncher cùng lúc.
- `MirrorCam` tạm gắn cả tiến trình vào mạng camera; câu trả lời dò tìm UDP tự gắn vào mạng có box (`BoxFeed.networkOf`).
