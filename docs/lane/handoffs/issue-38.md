# Bàn giao Issue #38 — đo và giảm trễ cam 70mai

- **Nhánh:** `lane/claude-ai-38` (nền `claude/project-thread-fed3lw` 3b7c020 = PR #36, **cần #36**).
- **Đã làm:** công cụ đo trễ bằng màn nháy (`DoTre.kt`), 4 cấu hình thử cho 70mai (`MirrorCam.testVariant70`), log `DOTRE`.
- **12/12 thêm:** CamGL (vẽ cam bằng GPU) + TLight quét nhanh màu đèn khi dừng. Giả lập /mnt/project-files/comma-openpilot/cam-70mai/gia-lap-gpu-den-nhanh-20261212.mp4 (Drive dự án, không trong repo).
- **Đang dở:** chưa có số đo thật.
- **Bước tiếp:** anh Kevin chạy đo khi xe đỗ → đọc log `DOTRE` (Actions → Đọc log, Issue #38).
  - Mọi cấu hình ≈ nhau và ≥1 s → trễ nằm phía cam (mã hoá/gửi của 70mai); hướng tiếp: so app 70mai hãng bằng cùng phép đo trên máy thứ hai, thử độ phân giải/bitrate luồng live qua CGI.
  - Một cấu hình thấp hơn rõ (≥0,3 s) → đưa thành mặc định cho 70mai (PR riêng, ChatGPT review Camera Engine).
- **Build/test:** gom bản build gộp; không build lẻ.
- **Rủi ro:** CamGL là SurfaceView: khi Overlay ở PiP (3D toàn màn) đã bringToFront cùng; cần xem thực tế có lệch khung với vạch không. Quét nhanh dựa vào hộp đèn đứng yên.
- **Rủi ro cũ:** cấu hình 1 (max_delay 0) từng làm luồng rung ở cam gương — chỉ dùng trong lúc đo; luồng /11 có thể không tồn tại (báo “không có hình”).

## 12/12 trưa — báo trước đổi đèn
- `TLight.Track.soon()` + `Snap.tlSoon` ('G' SẮP XANH / 'R' SẮP ĐỎ), `TlCycle.estimate` trả cả -3..0 (≤0 = tới mốc). Hiện HudBar/Bubble/Overlay. Giả lập ảnh: thư mục dự án cam-70mai/gia-lap-sap-xanh-sap-do-20261212.png.
- Build gộp thử từ nhánh này (workflow_dispatch) để anh đo DoTre.
