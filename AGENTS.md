# EVCarHUD LANE Unified Development — bắt buộc với tác vụ LANE
Phạm vi android-adas và docs/lane; không sửa firmware, tramsac, main hoặc nhánh Claude cũ.
Đọc docs/lane/START_HERE.md và các tài liệu được liên kết trước khi sửa. Source chuẩn luôn là HEAD mới nhất của lane/integration, không dùng SHA V160 cố định cho tác vụ sau.
1. Đọc Issues/PR đang mở; claim bằng comment ghi agent, base SHA, file/hàm, phạm vi, trạng thái IN_PROGRESS. Nếu đã có claim chồng lấn thì phối hợp trước, không sửa.
2. Tạo nhánh tác vụ mới từ lane/integration: lane/chatgpt-core/issue-N hoặc lane/claude-ai/issue-N. Không force push, không reset nhánh chung. Hai nhánh lane/chatgpt-core và lane/claude-ai là mốc khởi tạo; vì Git không cho ref cha và ref con cùng tồn tại, dùng tên tác vụ dạng lane/chatgpt-core-N hoặc lane/claude-ai-N thay thế.
3. Tôn trọng OWNERSHIP; file AdasService.kt dùng chung, claim theo hàm. Sửa tối thiểu, không chép cả file từ nhánh cũ.
4. PR vào lane/integration; ghi Issue, base SHA, changed files/functions, tests/log, limitations, rollback. Cập nhật HANDOFF bằng file riêng docs/lane/handoffs/issue-N.md để giảm conflict. Kiểm tra lại HEAD và conflict trước merge.
5. Không merge khi CI fail/pending; review bên còn lại hoặc chủ dự án, không tự coi build thành công là test thực địa. Chỉ integration phát hành APK thử unified, không xóa release cũ. Stable chỉ nâng khi chủ dự án duyệt thực địa.
6. Khi kết thúc, comment Issue bằng PR/commit, trạng thái, bước tiếp theo. Trả lời tiếng Việt. Không ghi secret/token hoặc dữ liệu nhạy cảm vào docs/log.

## Quy trình ba AI từ 08/12/2026
Đọc thêm docs/lane/TEAM_WORKFLOW.md. Gemini phụ trách Map Core ở repo evcarhud-3d-map; mọi tích hợp Android cần claim riêng và review của Claude/ChatGPT. Nhánh tác vụ Gemini dùng lane/gemini-map-N. Không đổi quyền sở hữu Camera/AI/HUD đã ghi trong OWNERSHIP. Khi hết request, ghi handoff và trạng thái BLOCKED hoặc READY_FOR_HANDOFF; agent tiếp quản kiểm tra HEAD, ghi claim chuyển giao, không tự merge. Quy trình firmware và backend chỉ là phối hợp liên repo, không cấp quyền sửa ngoài phạm vi LANE.
