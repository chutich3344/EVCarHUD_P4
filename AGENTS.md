# EVCarHUD — luật chung cho mọi AI (Claude, ChatGPT/Codex, Gemini/Jules)

Repo chutich3344/EVCarHUD_P4. Chủ dự án: anh Kevin — người test cuối và duyệt. Ba AI không nói chuyện trực tiếp với nhau: **GitHub là nơi gặp nhau duy nhất**. Mọi thứ AI khác cần để làm tiếp phải nằm trên GitHub (Issue, nhánh, PR, file bàn giao), không nằm trong lịch sử chat. Trả lời và viết tài liệu bằng tiếng Việt. Quy trình đầy đủ: [docs/QUY_TRINH.md](docs/QUY_TRINH.md).

## Nhánh chung (nền duy nhất)
| Phần | Thư mục | Nhánh chung | Phát hành |
|---|---|---|---|
| App LANE | android-adas, docs/lane | `lane/integration` | CI tự đăng `app-lan-unified-0.1.N` (APK) |
| Firmware HUD P4 | main, c6, CMakeLists.txt | `main` | CI đăng `ban-moi-nhat` (.bin) → /admin OTA |
| App EVCarHUD Charge | android-tramsac | `main` | CI |
| Bản đồ 3D | repo chutich3344/evcarhud-3d-map | `main` của repo đó | CI APK riêng; LANE chép vào assets/map3d |

Việc mới luôn tạo nhánh từ HEAD mới nhất của nhánh chung tương ứng. **Không nối PR chồng lên PR khác**; nếu buộc phải chờ PR khác thì ghi “cần #N” trong mô tả và đợi #N gộp xong rồi cập nhật nền.

**Package Play:** đọc bảng cố định tại [docs/lane/PLAY_APP_IDS.md](docs/lane/PLAY_APP_IDS.md) trước khi build AAB. Không đổi `applicationId` theo đoán, không build khi chưa có đủ biến ký của đúng app.

## Vòng làm việc
1. **Issue trước.** Việc nào cũng có Issue (mẫu “Việc mới” hoặc “Phản hồi test”). Bàn ở chat nào cũng phải kết thúc bằng Issue hoặc PR.
2. **Nhận việc.** Gắn nhãn `ai:claude` / `ai:chatgpt` / `ai:gemini` + `dang-lam`, comment: AI, base SHA, file/hàm sẽ sửa, phạm vi. Có người nhận chồng lấn thì phối hợp trên Issue trước, không sửa.
3. **Nhánh tác vụ.** `lane/claude-ai-N`, `lane/chatgpt-core-N`, `lane/gemini-map-N` (N = số Issue), hoặc nhánh do công cụ của AI đặt sẵn (ghi rõ trong Issue). Không force push, không reset nhánh chung.
4. **Push nhỏ, thường xuyên** — kể cả việc dở (tiêu đề commit có `WIP`). Việc chưa push coi như chưa có.
5. **PR vào nhánh chung** theo `.github/PULL_REQUEST_TEMPLATE/lane.md`: Issue, base SHA, file/hàm đổi, test/log, giới hạn, cách quay lui. Ghi changelog (`docs/LANE_CORE_CHANGELOG.md` cho LANE).
6. **Review chéo.** AI khác review (ChatGPT ↔ Claude; Gemini Code Assist tự review mọi PR). Nếu AI review vắng quá 24 h, CI xanh + Gemini Code Assist + anh Kevin duyệt là đủ. Không merge khi CI đỏ/đang chạy. Build xanh không phải test thực địa.
7. **Gộp và phát hành.** Chỉ nhánh chung phát hành bản cho anh test. Bản thử từ nhánh tác vụ chỉ khi anh xin (workflow_dispatch, tên có “thử”). Không xoá release cũ.
8. **Log + video quay về Issue.** App và HUD tự gửi log lên evcarhud.com/api/log kèm số bản; AI lấy log bằng workflow “Đọc log” (Actions → Đọc log, nhập số Issue). Video anh để trên Google Drive, dán link vào Issue.

## Tiếp sức khi hết request / hết hạn mức
- Cuối mỗi phiên (hoặc khi sắp hết lượt) cập nhật `docs/lane/handoffs/issue-N.md` theo [mẫu](docs/lane/handoffs/TEMPLATE.md): đã làm · đang dở · bước tiếp · cách build/test · rủi ro. Push.
- Không làm tiếp được: gắn nhãn `tiep-suc`, comment “TIẾP SỨC: cần ai làm tiếp bước …”.
- AI khác thấy `tiep-suc`: comment “NHẬN TIẾP: <tên AI>”, đổi nhãn ai:*, bỏ `tiep-suc`, làm tiếp **trên đúng nhánh đó** (commit thêm, không viết lại lịch sử), giữ file bàn giao cập nhật.
- Người nhận tiếp được sửa trong phạm vi Issue kể cả phần không thuộc mình; chủ phần (OWNERSHIP) review khi quay lại.

## Phân quyền
Xem [docs/lane/OWNERSHIP.md](docs/lane/OWNERSHIP.md). Chủ phần là người review bắt buộc, không phải người duy nhất được sửa. `AdasService.kt` dùng chung: nhận việc theo từng hàm. Sửa tối thiểu, không chép cả file từ nhánh cũ.

## Cấm
- Ghi secret/token/mật khẩu/khoá ký vào code, docs, log, Issue. Repo đang **public**.
- Gộp vào nhánh chung khi chưa có review hoặc CI chưa xanh; tự nâng bản ổn định (stable) khi anh chưa duyệt thực địa.
- Sửa firmware trong tác vụ LANE và ngược lại, trừ khi Issue ghi rõ cả hai đầu (ví dụ gói BLE mới).

## Quy trình ba AI (08/12, PR #35 ChatGPT)
Chi tiết phân công, hàng đợi PR và cổng nghiệm thu: [docs/lane/TEAM_WORKFLOW.md](docs/lane/TEAM_WORKFLOW.md). Gemini lead Map Core ở repo evcarhud-3d-map (nhánh tác vụ trong repo này: `lane/gemini-map-N`); Claude lead lớp tích hợp map trong app (map3d/, car/). Khi hết request: file bàn giao + nhãn `tiep-suc` (tương đương trạng thái READY_FOR_HANDOFF/BLOCKED); người nhận ghi claim chuyển giao, kiểm tra HEAD, không tự merge.
