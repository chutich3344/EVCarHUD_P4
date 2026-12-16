# MASTER TASK – LANE Auto Runner (EVCarHUD_P4)

Nguồn checklist duy nhất cho Live Status tại Issue #41 (MASTER CONTROL). File này nằm trong
`protected_paths` của Runner: agent trong phiên tự động **không** được sửa/tick; chỉ chủ dự án hoặc
phiên hạ tầng có người giám sát cập nhật, kèm bằng chứng trong AUTO_PROGRESS.md.

- Repo: chutich3344/EVCarHUD_P4 · module `android-adas` · integration `lane/integration`
- Nhánh hạ tầng Runner: `lane/auto-development` (không merge tự động, push Runner tắt)
- V219 đối chứng: run 47833526969 · commit 7959928a896b0e6d1f3b691e88697cf547248d47 · tag app-lan-thu-0.1.219-20261207-219
- V228 ứng viên: run 48932612328 · commit 4bc100b8e90a98a5468199ef61f5812c1664eebe · nhánh lane/claude-ai-38 (PR #39) · chưa nghiệm thu thực địa
- Quy tắc: AGENTS.md, CLAUDE.md, docs/lane/OWNERSHIP.md, docs/lane/TEAM_WORKFLOW.md

Trạng thái dùng: DONE · RUNNING · WAITING · BLOCKED · LOCKED · TESTING · APK READY.
Chỉ tick khi có bằng chứng (checkpoint, log test/build). Mục có `[auto:khóa]` do Runner tự tick khi có bằng chứng
(heartbeat10: chuỗi cập nhật ≥ 10 phút, mỗi lần cách ≤ 10 phút; handoff: hai checkpoint an toàn liên tiếp khác AI;
apk: APK lan-test đã xác minh build, chữ ký và đồng bộ Drive; activated: Runner đã chạy và gửi Live Status).
Trạng thái Runner, agent, commit, build, APK hiển thị ở đầu comment Live Status. Nghiệm thu thực địa chỉ do chủ dự án xác nhận.

## R0 – Thiết lập Auto Runner
- [x] DONE · Xác định đúng repository EVCarHUD_P4
- [x] DONE · Xác định module Android LANE (android-adas)
- [x] DONE · Bảo lưu V219 làm bản đối chứng (tag + commit còn trên origin)
- [x] DONE · Xác định V228 làm ứng viên baseline (lane/claude-ai-38, PR #39)
- [x] DONE · Tạo MASTER CONTROL Issue #41
- [x] DONE · Task LANE Auto Runner V2 cũ (EVCarHUD_Android) ở trạng thái Disabled
- [x] DONE · Runner cũ EVCarHUD_Android dừng hẳn qua Drain (PID 39952 tự thoát, không force kill)
- [x] DONE · Tạo nhánh lane/auto-development
- [x] DONE · Sao chép engine Auto Runner V2
- [x] DONE · Cấu hình GitHub đúng repository chutich3344/EVCarHUD_P4
- [x] DONE · Cấu hình đường dẫn Drive riêng EVCarHUD LANE/AUTO RELEASES
- [x] DONE · Tắt auto push
- [x] DONE · Tắt quản lý emulator dùng chung (emulator.ensure=false)
- [x] DONE · Cổng HOLD mặc định
- [x] DONE · Scope Guard cơ bản 12/12 (phiên trước)
- [x] DONE · Chặn tạo publish mới khi checkpoint không an toàn (test_unsafe_checkpoint_creates_no_publish)
- [x] DONE · Tạo tools/autorunner/prompt.md
- [x] DONE · Tạo MASTER_TASK_LANE.md
- [x] DONE · Tạo AUTO_PROGRESS.md
- [x] DONE · 10 Reporting Tests PASS (test_reporting.py)
- [x] DONE · Sửa lỗi V1 violations() luôn chặn vì main/, c6/ được Git theo dõi
- [x] DONE · Scope Guard mở rộng: commit, chưa commit, đổi tên, xóa, file bị ignore, tự bảo vệ cơ chế guard
- [x] DONE · Kiểm tra trước phiên và trước publish (pre_session_violations)
- [x] DONE · Bảo vệ publish tồn đọng khi HOLD/PAUSED/unsafe/claim/vi phạm/HEAD đổi
- [x] DONE · Không tự chuyển agent trên working tree không an toàn (unit test)
- [x] DONE · Vi phạm chuyển BLOCKED + PAUSED + HOLD, chỉ mở lại bằng lệnh chủ repo
- [x] DONE · Xác minh JAVA_HOME (JBR 17.0.14), Android SDK (build-tools 34–36), Gradle 8.14.3
- [x] DONE · Build thử assembleDebug V228 thành công (worktree riêng, nhánh cục bộ lane/candidate-v228)
- [x] DONE · Thư mục Drive EVCarHUD LANE riêng tư (chỉ owner, không chia sẻ link)
- [x] DONE · Bản R1.0/R1.1 cũ (EVCarHUD_Android) đánh dấu LEGACY – WRONG REPOSITORY, không xóa
- [x] DONE · Tạo Scheduled Task riêng LANE P4 Auto Runner V2 (Disabled)
- [x] DONE · Kiểm tra cách ly tự động (AUTO_RUNNER_LANE.ps1 -Action Isolation) chặn khi Runner khác còn chạy
- [x] DONE · Tạo GitHub Live Checklist tại Issue #41
- [x] DONE · Smoke probe hai CLI ở thư mục tạm chỉ đọc: codex pong, claude pong
- [x] DONE · Khóa ký lan-test.jks: fingerprint trùng V219 và V228 (1bc3dfdd…c06d), chủ dự án duyệt dùng cho APK kiểm thử
- [x] DONE · Auto Release: build từ commit checkpoint, ký lan-test, kiểm chữ ký/package/model, không ghi đè, upload Drive riêng tư
- [x] DONE · Kiểm tra tài nguyên trước mỗi phiên (Runner 3D Map, Runner LANE cũ, Gradle ngoài repo) → WAITING
- [ ] TESTING · APK kiểm thử đầu tiên được xác minh và đồng bộ Drive [auto:apk]
- [ ] TESTING · Nghiệm thu baseline V228 (build PASS; chưa cài đặt/thực địa)
- [ ] WAITING · Cách ly với Runner 3D Map quan sát trên phiên thật (hạn mức CLI dùng chung tài khoản)
- [ ] WAITING · Nghiệm thu báo cáo tự động 10 phút (cần Runner chạy thật > 10 phút) [auto:heartbeat10]
- [ ] WAITING · Nghiệm thu chuyển giao Codex ↔ Claude trên phiên thật [auto:handoff]
- [ ] WAITING · Nghiệm thu Auto Runner V2 toàn phần
- [ ] LOCKED · Kích hoạt Auto Runner LANE P4 (chủ dự án chạy -Action Activate sau khi R0 đạt) [auto:activated]

## R1 – 70mai Latency Diagnostics
- [ ] LOCKED · Đọc Issue #21 và #38
- [ ] LOCKED · Tận dụng DoTre và diagnostics hiện có
- [ ] LOCKED · Đo độ trễ đầu cuối
- [ ] LOCKED · Đo decode latency
- [ ] LOCKED · Đo queue delay
- [ ] LOCKED · Đo render latency
- [ ] LOCKED · Đo inference latency
- [ ] LOCKED · So sánh 720p và 1080p
- [ ] LOCKED · Xác định nguyên nhân gốc
- [ ] LOCKED · Lập báo cáo đo thực tế

## R2 – Camera Optimization
- [ ] LOCKED · Tối ưu pipeline nhận hình
- [ ] LOCKED · Giảm backlog
- [ ] LOCKED · Kiểm tra MediaCodec
- [ ] LOCKED · Giảm độ trễ preview
- [ ] LOCKED · Tối ưu reconnect 70mai
- [ ] LOCKED · Ghi nhớ camera mặc định
- [ ] LOCKED · Tự kết nối Wi-Fi 70mai
- [ ] LOCKED · Bảo toàn Android Auto có dây
- [ ] LOCKED · Kiểm thử ổn định

## R3 – Performance & Thermal
- [ ] LOCKED · Tối ưu CPU/GPU/NPU
- [ ] LOCKED · Kiểm tra inference ONNX và khả năng QNN
- [ ] LOCKED · Tối ưu FPS
- [ ] LOCKED · Giảm nhiệt độ điện thoại
- [ ] LOCKED · Kiểm tra sử dụng RAM
- [ ] LOCKED · Benchmark khi xe đứng yên
- [ ] LOCKED · Tự hủy benchmark khi xe di chuyển

## R4 – AI Vision & ADAS
- [ ] LOCKED · YOLO Vehicle Detection
- [ ] LOCKED · Vehicle Tracking
- [ ] LOCKED · Lane Fusion
- [ ] LOCKED · Motorcycle Cut-in
- [ ] LOCKED · FCW
- [ ] LOCKED · Traffic Light ngày và đêm
- [ ] LOCKED · Đèn đỏ/vàng/xanh
- [ ] LOCKED · Đèn mũi tên
- [ ] LOCKED · Đếm giây
- [ ] LOCKED · Cảnh báo âm thanh
- [ ] LOCKED · Giảm false positive
- [ ] LOCKED · Loại bỏ kết quả AI quá hạn
- [ ] LOCKED · Reset tracking khi đổi hoặc mất camera

## R5 – EVCarHUD Map Integration
- [ ] LOCKED · Đánh giá Map Adapter
- [ ] LOCKED · Tích hợp bản đồ EVCarHUD đã nghiệm thu
- [ ] LOCKED · Đồng bộ GPS và dẫn đường
- [ ] LOCKED · Đồng bộ tốc độ và biển báo
- [ ] LOCKED · Giữ khả năng tương tác bản đồ trong lúc dẫn đường
- [ ] LOCKED · Không sửa trực tiếp repository Map

## R6 – Android Auto & Dual Screen
- [ ] LOCKED · Android Auto có dây
- [ ] LOCKED · Tương thích VF6/VF7
- [ ] LOCKED · LANE bên trái, bản đồ bên phải
- [ ] LOCKED · Chuyển Single/Dual Screen
- [ ] LOCKED · FCW không che bản đồ
- [ ] LOCKED · Giữ điều khiển OEM
- [ ] LOCKED · Tối ưu giao diện và tỷ lệ hiển thị

## R7 – Trip & Diagnostics
- [ ] LOCKED · Nhật ký hành trình
- [ ] LOCKED · Log camera
- [ ] LOCKED · Log AI
- [ ] LOCKED · Log kết nối
- [ ] LOCKED · Log nhiệt độ
- [ ] LOCKED · Upload log riêng tư
- [ ] LOCKED · Loại bỏ thông tin nhạy cảm

## R8 – Final Regression
- [ ] LOCKED · Kiểm thử Camera
- [ ] LOCKED · Kiểm thử ADAS
- [ ] LOCKED · Kiểm thử Traffic Light
- [ ] LOCKED · Kiểm thử Digital HUD
- [ ] LOCKED · Kiểm thử BLE
- [ ] LOCKED · Kiểm thử Android Auto
- [ ] LOCKED · Kiểm thử Map
- [ ] LOCKED · Kiểm thử độ ổn định dài hạn
- [ ] LOCKED · Build APK nghiệm thu
- [ ] LOCKED · Người dùng nghiệm thu thực tế

## Cổng mở khóa
- R1 chỉ mở khi R0 đạt và chủ dự án phê duyệt; không sửa hành vi camera trước khi có số liệu.
- R2 chỉ mở sau kết quả R1 thực tế và phê duyệt của chủ dự án. R3–R8 là roadmap, chưa được phép triển khai.
- APK: chỉ build debug ký khóa kiểm thử lan-test (đã duyệt), không AAB/Store/production signing; tên LANE-Rx.y-<yyyymmddHHMMSS>-test.apk;
  thư mục Drive riêng tư `EVCarHUD LANE/AUTO RELEASES/Rx.y (<build>)`; LATEST_RELEASE.md chỉ cập nhật khi APK READY.
