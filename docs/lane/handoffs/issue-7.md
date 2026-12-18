# Bàn giao Issue #7 — AAB mới cho Play + MCP Serena
AI đang giữ: OpenCode (agent) · Nhánh: `tiem/viec-7-mxsn1jzz` · Cập nhật: 18/12/2026

## 1. Đã làm
- Ngoài repo: sửa `C:\Users\KEVIN\.config\opencode\opencode.json`, thêm `--python 3.13` và `"protocol": "2026-07-28"` cho MCP `serena`. Nguyên nhân lỗi: `uvx --from git+...` chọn Python 3.15.2, `tiktoken==0.12.0` không có wheel cp315 nên build sdist cần Rust (máy không có). `opencode mcp list` báo `serena connected` sau sửa.
- `android-adas/app/build.gradle.kts`: `applicationId` đọc `LANE_PLAY_APPLICATION_ID` khi có, mặc định vẫn `com.evcarhud.adas`. File thuộc ChatGPT theo OWNERSHIP, cần review khi quay lại.
- Play Console báo cần package `evcarhud.com`; sau khi chủ dự án chốt, package đích là **`com.evcarhud.lane`** (bản V228).
- Build từ HEAD `0f86e61` + thay đổi trên:
  - `gradlew.bat testDebugUnitTest --no-daemon`: BUILD SUCCESSFUL, 24 test, 0 fail/error/skip (chạy với package override).
  - `gradlew.bat :app:bundleRelease --no-daemon`: BUILD SUCCESSFUL (có lint), `app/build/outputs/bundle/release/app-release.aab`.
  - Kiểm chứng AAB cuối: `com.evcarhud.lane`, `versionCode=337`, `versionName=0.1.237`; 43 735 463 byte; SHA-256 `BD7544CE1221E8E32142C8836C1368197FB635CE476224D922F89A711E690BBC`; `jarsigner -verify` → jar verified, ký bởi `CN=EVCarHUD Lan test`.
  - Bản sao gửi anh: `C:\Users\KEVIN\Downloads\EVCarHUD-LANE-vc337-com.evcarhud.lane-lan-test.aab` (cùng SHA-256). Bản vc335 (`com.evcarhud.adas`) và vc336 (`evcarhud.com`) chỉ để lại trong build outputs; bản sao Downloads sai package đã xoá.

## 2. Đang dở
- Chưa có `LANE_UPLOAD_*` trên máy build nên bản vc337 **ký lan-test, chưa đủ điều kiện upload Play**. Không ghi khoá/mật khẩu vào repo.

## 3. Bước tiếp theo (AI nhận tiếp làm theo thứ tự)
1. Chủ dự án cung cấp upload key qua biến môi trường (không dán vào chat/Issue), giữ `LANE_VERSION_CODE` lớn hơn bản cao nhất trên Play.
2. Chạy lại `:app:bundleRelease` với đủ 4 biến `LANE_UPLOAD_STORE_FILE/_STORE_PASSWORD/_KEY_ALIAS/_KEY_PASSWORD` và `LANE_PLAY_APPLICATION_ID=com.evcarhud.lane`; xác minh signer không còn là lan-test.
3. Upload vào **Internal testing** của app có package `com.evcarhud.lane`; không đẩy Production khi chưa duyệt thực địa.

## 4. Cách build / test
- Build: `cd android-adas`, `set LANE_PLAY_APPLICATION_ID=com.evcarhud.lane`, `set LANE_VERSION_CODE=337`, `gradlew.bat :app:bundleRelease --no-daemon`.
- Test: `gradlew.bat testDebugUnitTest --no-daemon` (24/24). Chưa có test xe/HUD thật, chưa upload Play.

## 5. Rủi ro / chú ý
- Rủi ro 16 KB (ffmpeg/javacpp/onnxruntime): Play có thể chặn AAB; chưa thử upload.
- AAB ký lan-test chỉ cài đè bản thử, Play sẽ từ chối nếu upload trực tiếp.
- `ShareLink.kt` / manifest giữ action `com.evcarhud.adas.NAVIGATE`; app Charge gửi bằng `setPackage("com.evcarhud.adas")` nên **không gọi được** bản `com.evcarhud.lane`. Cần duyệt đổi cả hai đầu nếu muốn giữ luồng dẫn đường từ Charge.
- Không đổi namespace/`applicationId` mặc định; bản cài đè hiện hữu vẫn là `com.evcarhud.adas`.
