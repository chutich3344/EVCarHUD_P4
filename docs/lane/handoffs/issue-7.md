# Bàn giao Issue #7 — AAB mới cho Play + MCP Serena
AI đang giữ: OpenCode (agent) · Nhánh: `tiem/viec-7-mxsn1jzz` · Cập nhật: 18/12/2026

## 1. Đã làm
- Ngoài repo: sửa `C:\Users\KEVIN\.config\opencode\opencode.json`, thêm `--python 3.13` và `"protocol": "2026-07-28"` cho MCP `serena`. Nguyên nhân lỗi: `uvx --from git+...` chọn Python 3.15.2, `tiktoken==0.12.0` không có wheel cp315 nên build sdist cần Rust (máy không có). `opencode mcp list` báo `serena connected` sau sửa.
- `0f86e61` (nền, không đổi): build AAB release từ HEAD này với `LANE_VERSION_CODE=335`.
  - `gradlew.bat testDebugUnitTest --no-daemon`: BUILD SUCCESSFUL, 24 test, 0 fail/error/skip.
  - `gradlew.bat :app:bundleRelease --no-daemon`: BUILD SUCCESSFUL (có lint), `app/build/outputs/bundle/release/app-release.aab`.
  - Kiểm chứng: `com.evcarhud.adas`, `versionCode=335`, `versionName=0.1.235`; 43 735 459 byte; SHA-256 `45B9DBB7247FD27941A2F1FD659D37D685AA03606F579866DDF502256667AA40`; `jarsigner -verify` → jar verified, ký bởi `CN=EVCarHUD Lan test`.
  - Bản sao gửi anh: `C:\Users\KEVIN\Downloads\EVCarHUD-LANE-vc335-ky-lan-test.aab` (cùng SHA-256).

## 2. Đang dở
- Chưa có `LANE_UPLOAD_*` trên máy build nên bản vc335 **ký lan-test, chưa đủ điều kiện upload Play**. Không ghi khoá/mật khẩu vào repo.

## 3. Bước tiếp theo (AI nhận tiếp làm theo thứ tự)
1. Chủ dự án cung cấp upload key qua biến môi trường (không dán vào chat/Issue), giữ `LANE_VERSION_CODE` lớn hơn bản cao nhất trên Play.
2. Chạy lại `:app:bundleRelease` với đủ 4 biến `LANE_UPLOAD_STORE_FILE/_STORE_PASSWORD/_KEY_ALIAS/_KEY_PASSWORD`; xác minh signer không còn là lan-test.
3. Upload vào **Internal testing** của `com.evcarhud.adas`; không đẩy Production khi chưa duyệt thực địa.

## 4. Cách build / test
- Build: `cd android-adas`, `set LANE_VERSION_CODE=335`, `gradlew.bat :app:bundleRelease --no-daemon`.
- Test: `gradlew.bat testDebugUnitTest --no-daemon` (24/24). Chưa có test xe/HUD thật, chưa upload Play.

## 5. Rủi ro / chú ý
- Rủi ro 16 KB (ffmpeg/javacpp/onnxruntime): Play có thể chặn AAB; chưa thử upload.
- AAB ký lan-test chỉ cài đè bản thử, Play sẽ từ chối nếu upload trực tiếp.
- `build.gradle.kts` thuộc ChatGPT theo OWNERSHIP; phiên này không sửa file đó.
