# Quy trình làm việc EVCarHUD (07/12/2026, anh Kevin duyệt)

GitHub là trung tâm: ba AI (Claude, ChatGPT/Codex, Gemini/Jules + Code Assist) gặp nhau qua Issue, nhánh, PR và file bàn giao. Anh Kevin test cuối và duyệt. Luật ngắn: [AGENTS.md](../AGENTS.md). Sơ đồ: https://claude.ai/artifact/MjVpXxcj5aVCQHjoGjVst7

## Vòng 8 bước
1. **Anh test xe** bản mới nhất từ nhánh chung (APK `app-lan-unified-0.1.N`, firmware `ban-moi-nhat` / OTA).
2. **Phản hồi thành Issue** (mẫu “Phản hồi test”: bản, giờ, link video Drive, mô tả). Anh nói với AI nào, AI đó mở Issue giúp.
3. **Chia việc bằng nhãn** `ai:claude` / `ai:chatgpt` / `ai:gemini` theo [OWNERSHIP](lane/OWNERSHIP.md); trạng thái `dang-lam` → `cho-review` → `cho-anh-test`.
4. **AI làm trên nhánh tác vụ** từ HEAD nhánh chung, push nhỏ, cập nhật `docs/lane/handoffs/issue-N.md`.
5. **CI + review chéo.** Vắng review quá 24 h: CI xanh + Gemini Code Assist + anh duyệt.
6. **Gộp nhánh chung**: app → `lane/integration`, firmware/app Charge → `main`. Anh bấm merge (hoặc giao một AI gộp).
7. **Phát hành tự động** chỉ từ nhánh chung, ghi chú thay đổi lấy từ PR.
8. **Log + video**: app/HUD tự gửi log lên evcarhud.com/api/log; AI chạy workflow **Đọc log** (Actions → Đọc log → nhập số Issue, từ khoá, bản) để dán đoạn log đã lọc vào Issue. Video anh up Drive.

## Tiếp sức (khi một AI hết request)
| Bước | Ai | Làm gì |
|---|---|---|
| Trước khi dừng | AI đang làm | push hết, cập nhật file bàn giao 5 mục ([mẫu](lane/handoffs/TEMPLATE.md)), gắn `tiep-suc` |
| Nhận | AI còn lượt | comment `NHẬN TIẾP: <AI>`, đổi nhãn ai:*, bỏ `tiep-suc`, làm tiếp đúng nhánh |
| Quay lại | AI chủ phần | đọc file bàn giao, review commit của người nhận tiếp |

## Nhãn
`ai:claude`, `ai:chatgpt`, `ai:gemini`, `tiep-suc`, `dang-lam`, `cho-review`, `cho-anh-test`, `phan-hoi-test`, `app-lane`, `firmware`, `ban-do`.

## Cài đặt một lần (anh Kevin)
- Secret `LOG_TOKEN` trong Settings → Secrets and variables → Actions (cho workflow Đọc log).
- Nối Gemini Code Assist + Jules và ChatGPT/Codex vào repo; tuỳ chọn tạo bảng GitHub Project “EVCarHUD” lọc theo nhãn.
- Repo đang public: log dán vào Issue là công khai (workflow đã lọc và che toạ độ).
