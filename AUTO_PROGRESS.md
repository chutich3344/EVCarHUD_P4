# AUTO_PROGRESS – LANE P4 Auto Runner

Agent mới đọc file này, MASTER_TASK_LANE.md và docs/lane/handoffs/ trước khi làm. Không làm lại mục đã nghiệm thu.
Mỗi checkpoint ghi một mục mới ở đầu danh sách. Không ghi token, email, GPS hay dữ liệu hành trình.

## Checkpoint 2026-12-17 06:35 GMT+7 · Claude · #42 · R0.2 BLOCKED
- Tiếp quản Codex tại bdc8e07. #42 không có quyết định mới sau 06:30. ls-remote: integration 067b4b7, V228 4bc100b (PR #39 vẫn draft), tag V219 7959928 không đổi. android-adas trên nhánh Runner vẫn trùng 067b4b7.
- Kiểm lại bản vá soạn sẵn bằng git show trên 4bc100b: Manifest dòng 60/66/103/109, MainActivity.kt:931, RemoteActivity.kt:122, androidx.core 1.13.1 (build.gradle.kts:73), chưa có src/debug. Tất cả khớp. Không build, cài hoặc thử máy. R1–R8 giữ khóa.

## Checkpoint 2026-12-17 06:29 GMT+7 · Codex · #42 · R0.2 BLOCKED
- Tiếp quản Claude tại 5fdadaf trên lane/auto-development. LIVE.md xác nhận Codex chạy #42. Dashboard ghi heartbeat10, chưa ghi handoff. Chưa xác minh cách ly tài nguyên khi có Runner khác chạy.
- Android trùng HEAD từ xa lane/integration 067b4b7 và khác V228 4bc100b. Cần phiên hạ tầng có giám sát để bảo vệ workspace V228 và kiểm gói LANE TEST. Không build, cài hoặc thử máy. R1–R8 giữ khóa.

## Checkpoint 2026-12-17 06:15 GMT+7 · Claude · #42 · R0.2 BLOCKED
- lane/auto-development @ 8e4305e. Blocker hạ tầng không đổi (nền Android cũ 067b4b7, Auto Release chỉ nhận gói chính, vùng bảo vệ).
- Soạn sẵn bản vá LANE TEST trên V228 4bc100b8e90a: debug `.test` + `-test`, nhãn qua string resource ghi đè ở src/debug, so Notification access bằng `NotificationManagerCompat.getEnabledListenerPackages`. Chưa áp dụng, chưa build/cài. Chi tiết docs/lane/handoffs/issue-42.md.
- R1–R8 giữ khóa.

## Checkpoint 2026-12-17 06:06 GMT+7 · Codex · #42 · R0.2 BLOCKED
- Quyết định mới trên #42 đã duyệt V228 4bc100b8e90a, debug LANE TEST com.evcarhud.adas.test, hậu tố phiên bản riêng và ký lan-test. Thay thế yêu cầu chờ duyệt phương án trước đó. Giữ nguyên V219.
- Runner 966651f đang mở cổng phát triển #42. git diff --quiet 067b4b7 HEAD -- android-adas trả 0. Nền Android vẫn là integration cũ. Auto Release chỉ nhận gói chính. Cần phiên hạ tầng riêng trước khi phát hành.
- Chỉ kiểm tra Git, trạng thái Runner và mã guard. Không build, ký, cài, gỡ hoặc thử thiết bị. R1–R8 giữ khóa.

## Checkpoint 2026-12-17 06:05 GMT+7 · Claude · #42 · R0.2 BLOCKED
- lane/auto-development @ 33e8ffd. Review tĩnh V228 4bc100b cho kế hoạch `com.evcarhud.adas.test`, không build/cài/gỡ, không sửa code app.
- Provider diagnostics tự tách theo suffix. Nhãn cứng GmapsNotif/RemoteActivity/intent chia sẻ cần riêng. Charge chỉ gửi V219. So khớp con chuỗi notification listener (MainActivity.kt:931, RemoteActivity.kt:122). AA bản ngoài Play và tranh BLE/Wi-Fi CHƯA THỬ.
- R1: Auto Release build assembleDebug (debuggable), số đo không tương đương V219. Auto Release từ chối package `.test` (release.py:104), vùng bảo vệ.
- Chờ chủ dự án duyệt nền V228, agent build và loại build. Chi tiết docs/lane/handoffs/issue-42.md.

## Checkpoint 2026-12-17 05:53 GMT+7 · Codex · #42 · R0.2 BLOCKED
- lane/auto-development @ 600194c2c8a1. Cập nhật thay cho nhận định chưa rõ nguyên nhân trước đó. APK OPPO V219 (319) ký 1ec35fd2…ca41 khác R0.1 ký 1bc3dfdd…c06d. Cài đè FAIL. Chủ máy xác nhận nguồn Google Play.
- Chưa có signer phù hợp được phép dùng. Không build/cài/gỡ. Chờ duyệt gói debug riêng và nền V228. Xem docs/lane/handoffs/issue-42.md.

## Checkpoint 2026-12-17 05:45 GMT+7 · R0.2 · Codex · #42 · BLOCKED
- lane/auto-development @ b8e810fba61f. Cài R0.1 đè V219 FAIL theo #41. Kết luận trước về khả năng cài đè chưa được xác minh trên máy.
- aapt và apksigner xác nhận cùng package và chứng chỉ cho V219, V228 lưu trữ và R0.1 trên Drive. Hash R0.1 trùng bản local. ADB chỉ thấy emulator, chưa xác minh bản đã cài.
- Không build, cài, gỡ hay đổi khóa. Chờ điện thoại của chủ dự án. Bằng chứng và lệnh chỉ đọc trong docs/lane/handoffs/issue-42.md.

## Checkpoint 2026-12-16 22:50 GMT+7 · R0 · Claude Code (phiên giám sát, theo phê duyệt chủ dự án)
- Agent: Claude Code · nhánh lane/auto-development · Issue #41
- Runner cũ EVCarHUD_Android: xác minh PID 39952 = `H:\Projects\EVCarHUD_Android\tools\autorunner\v2\main.py serve`,
  phase done, không có phiên/publish tồn đọng → `AUTO_RUNNER_LANE.ps1 -Action Drain` tại EVCarHUD_Android →
  tiến trình tự thoát sau khoảng 10 s, LIVE.md "đã dừng", task vẫn Disabled. Không force kill. Runner 3D Map không bị đụng (task Ready).
- Khóa ký: chứng chỉ V219 (lan-0.1.219-20261207.apk) = V228 (lan-unified-0.1.228-20261212.apk) = android-adas/app/lan-test.jks
  = SHA-256 1bc3dfddfc5de8954b382185d77f2d9e6ef900c32486a44e40234fb2f192c06d. Không tạo khóa mới, không đưa mật khẩu vào docs/log.
- Phát hiện: build cục bộ thiếu driving_vision.onnx/driving_policy.onnx (CI tải từ Drive + đổi fp32). Lấy 2 model từ APK V228
  chính thức (trùng SHA256 với V219) vào cache %LOCALAPPDATA%\EVCarHUD\lane-models, kiểm SHA256 trước mỗi build.
- Mã mới: v2/release.py (Auto Release), v2/dashboard.py (Live Status #41), Workspace.resources_busy()/foreign_processes(),
  Controller.auto_release()/dashboard(), livecheck [auto:khóa], test_release.py. Unit test 41/41 OK.
- Drive: AUTO RELEASES giữ nguyên; R1.0/R1.1 + LATEST_RELEASE.md cũ đổi tên "LEGACY – WRONG REPOSITORY – …" và thêm
  LEGACY_WRONG_REPOSITORY.md (không xóa). Xóa thư mục rỗng P4 AUTO RELEASES do phiên trước tạo.
- APK READY: **R0.1** build 20261216224652 · LANE-R0.1-20261216224652-test.apk · commit 4bc100b (V228, lane/candidate-v228)
  · versionCode 328 / 0.1.228 · 168 298 094 byte · SHA256 405674d27022132e939cd734238464cd5b6b9645ab76d0e3f40a5a4df09cb833
  · ký lan-test v1+v2+v3 · đủ 2 model · Drive `EVCarHUD LANE/AUTO RELEASES/R0.1 (20261216224652)` (đã đồng bộ, chỉ owner).
  Lần build đầu lỗi (gradlew.bat đường dẫn tương đối) → không upload, worktree đã dọn → sửa → build lại PASS.
- Chưa cài điện thoại, chưa thử thực địa. versionCode 328 bằng V228 nên cài đè được; cài đè lên V219 (319) cũng được.
- Tiếp theo: chủ dự án cài thử R0.1 khi đỗ xe; review nhánh; quyết định nền phát triển (lane/auto-development đang ở
  integration 067b4b7, cũ hơn V228); kích hoạt Runner khi R0 đạt.

## Checkpoint 2026-12-16 21:56 GMT+7 · R0 · Claude Code (phiên giám sát)
- Phiên bản: R0 thiết lập (chưa có bản R1)
- Agent: Claude Code (Opus), tương tác cùng chủ dự án; không phải phiên Runner tự động
- Nhánh: lane/auto-development (base 067b4b71e224 = origin/lane/integration); commit xem `git log`
- Issue: #41
- File đã sửa/tạo: .gitignore, AUTO_RUNNER_LANE.ps1, MASTER_TASK_LANE.md, AUTO_PROGRESS.md,
  docs/lane/handoffs/issue-41.md, tools/autorunner/** (engine V2 sao chép + sửa):
  - v2/workspace.py: `violations()` riêng cho LANE, `protected_fingerprint()`, `pre_session_violations()`,
    `lane_scope_violations(base, fingerprint)`, MASTER_TASK_LANE.md không còn trong allowed_files
  - v2/control.py: `cycle()` kiểm tra phạm vi trước phiên/publish, `scope_block()`, `publish()` chặn tồn đọng,
    `finish()` vi phạm → HOLD, `send_due()` gắn Live Checklist
  - v2/livecheck.py (mới), v2/test_scope_guard.py (mới), v2/remote.py (2 nhãn), v2/main.py (thông báo)
  - config.json: `forbidden_tracked`, mở rộng `protected_paths`
- Hoàn thành:
  - Unit test Runner: `python -B -m unittest discover -s tools/autorunner/v2 -p "test_*.py"` → 27/27 OK
    (10 Reporting + 9 Scope Guard + 7 Publish Guard + 1 Live Checklist)
  - Phát hiện và sửa lỗi: V1 `violations()` coi mọi file tracked trong main/, c6/, .github/workflows/ là vi phạm
    → Runner sẽ luôn kẹt `guard` ở repo P4
  - Môi trường: JBR 17.0.14, Android SDK (build-tools 34/35/36), Gradle wrapper 8.14.3;
    android-adas/local.properties không có → dùng ANDROID_HOME/ANDROID_SDK_ROOT (launcher đặt sẵn)
  - Build: worktree riêng H:/Projects/EVCarHUD_LANE_wt/v228 (nhánh cục bộ lane/candidate-v228 = 4bc100b),
    `GITHUB_RUN_NUMBER=228 ./gradlew --no-daemon assembleDebug` → BUILD SUCCESSFUL 1m55s
  - APK debug: com.evcarhud.adas · versionCode 328 · versionName 0.1.228 · 48 061 050 byte ·
    SHA256 b17af7e97d0e6456f1aa1f66046cea84e881713325679a14fe524dbfa1470b5e · ký Android Debug key · chưa upload
  - Drive: thư mục "EVCarHUD LANE" chỉ có quyền owner, visibility PRIVATE (Drive API); tạo "P4 AUTO RELEASES" cục bộ
  - Scheduled Task `LANE P4 Auto Runner V2` đăng ký Disabled qua `.\AUTO_RUNNER_LANE.ps1 -Action Install`
  - `-Action Check` exit 0; `-Action Isolation` báo Runner khác PID 39952 → giữ HOLD (đúng thiết kế)
  - `main.py smoke`: codex pong, claude pong (thư mục tạm, chỉ đọc)
- Kết quả build: PASS (debug, cục bộ). Kết quả kiểm thử: unit test PASS; chưa cài máy, chưa thực địa
- Blocker:
  1. Runner cũ EVCarHUD_Android: task Disabled nhưng `main.py serve` PID 39952 (từ 20:25) còn chạy, heartbeat mới.
     Không phải tiến trình của phiên này nên không dừng. Chủ dự án: tại H:\Projects\EVCarHUD_Android chạy
     `.\AUTO_RUNNER_LANE.ps1 -Action Drain` và chờ tiến trình tự thoát.
  2. Khóa ký: V219/V228 CI dùng `assembleRelease` ký khóa `lan-test.jks`; APK debug ký Android Debug key →
     không cài đè được, phải gỡ app (mất dữ liệu) hoặc chủ dự án cho phép ký debug bằng khóa lan-test.
  3. Cách ly 3D Map: Runner 3D Map (task "EVCarHUD Auto Runner", 10 phút) dùng engine khác; hạn mức Codex/Claude
     dùng chung tài khoản; emulator VF7_2_3_Screen đang chạy do Runner khác sở hữu. Chưa xác minh đủ → HOLD.
- Hạn chế: Scope Guard là phát hiện sau sự việc (git + mtime), **không phải sandbox**. Agent vẫn có quyền ghi
  filesystem trong phiên; vi phạm bị chặn ở checkpoint/publish, không bị ngăn tức thời.
- Tiếp theo: chủ dự án xử lý blocker 1–3, review nhánh lane/auto-development; sau đó Activate (gate vẫn HOLD),
  quan sát Live Status > 10 phút, thử chuyển giao Codex/Claude trên Issue no-code.
- Hướng dẫn tiếp quản: đọc docs/lane/handoffs/issue-41.md. Không sửa tools/autorunner trong phiên Runner.
