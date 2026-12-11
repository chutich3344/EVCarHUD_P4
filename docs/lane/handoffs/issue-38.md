# Bàn giao Issue #38 — đo và giảm trễ cam 70mai

- **Nhánh:** `lane/claude-ai-38` (nền `claude/project-thread-fed3lw` 3b7c020 = PR #36, **cần #36**).
- **Đã làm:** công cụ đo trễ bằng màn nháy (`DoTre.kt`), 4 cấu hình thử cho 70mai (`MirrorCam.testVariant70`), log `DOTRE`.
- **Đang dở:** chưa có số đo thật.
- **Bước tiếp:** anh Kevin chạy đo khi xe đỗ → đọc log `DOTRE` (Actions → Đọc log, Issue #38).
  - Mọi cấu hình ≈ nhau và ≥1 s → trễ nằm phía cam (mã hoá/gửi của 70mai); hướng tiếp: so app 70mai hãng bằng cùng phép đo trên máy thứ hai, thử độ phân giải/bitrate luồng live qua CGI.
  - Một cấu hình thấp hơn rõ (≥0,3 s) → đưa thành mặc định cho 70mai (PR riêng, ChatGPT review Camera Engine).
- **Build/test:** gom bản build gộp; không build lẻ.
- **Rủi ro:** cấu hình 1 (max_delay 0) từng làm luồng rung ở cam gương — chỉ dùng trong lúc đo; luồng /11 có thể không tồn tại (báo “không có hình”).
