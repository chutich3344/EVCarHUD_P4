# Bắt đầu tại đây
Quy trình chủ dự án duyệt 03/12/2026. Repo chutich3344/EVCarHUD_P4. Hai AI đọc cùng nguồn, không cần lịch sử chat. Luôn lấy HEAD lane/integration trước việc mới.
- [Trạng thái](CURRENT_STATE.md), [bàn giao V160](HANDOFF.md), [phân quyền](OWNERSHIP.md), [nhiệm vụ](TASKS.md), [lỗi](KNOWN_ISSUES.md), [test](TEST_RESULTS.md), [kiến trúc](ARCHITECTURE.md), [changelog](CHANGELOG.md).
- [Quy tắc](../../AGENTS.md). Issues #21 Camera, #22 AI, #23 QA.
- lane/stable: mốc khởi tạo V160 chưa được duyệt thực địa; không gọi là bản an toàn/chính thức. lane/integration: nền duy nhất cho bản tiếp theo.
- Nhánh cũ giữ nguyên, không merge toàn bộ lịch sử cũ. Tác vụ mới bắt đầu bằng issue và nhánh lane/chatgpt-core-N, lane/claude-ai-N hoặc lane/gemini-map-N (Gemini: Map Core ở repo evcarhud-3d-map, xem TEAM_WORKFLOW.md).
