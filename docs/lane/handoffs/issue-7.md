# Bàn giao Issue #7 — AAB mới cho Play + MCP Serena
AI đang giữ: OpenCode (agent) · Nhánh: `tiem/viec-7-mxsn1jzz` · Cập nhật: 18/12/2026

## 1. Đã làm
- Ngoài repo: sửa `C:\Users\KEVIN\.config\opencode\opencode.json`, thêm `--python 3.13` và `"protocol": "2026-07-28"` cho MCP `serena`. Nguyên nhân lỗi: `uvx --from git+...` chọn Python 3.15.2, `tiktoken==0.12.0` không có wheel cp315 nên build sdist cần Rust (máy không có). `opencode mcp list` báo `serena connected` sau sửa.
- `android-adas/app/build.gradle.kts`: `applicationId` đọc `LANE_PLAY_APPLICATION_ID` khi có, mặc định vẫn `com.evcarhud.adas`. File thuộc ChatGPT theo OWNERSHIP, cần review khi quay lại.
- Play Console báo cần package **`evcarhud.com`**. Đính chính theo góp ý của Intern (Mùi): `com.evcarhud.lane` **không** phải package V228. Kiểm chứng: `git show 4bc100b:android-adas/app/build.gradle.kts` và `origin/lane/integration` đều dùng `com.evcarhud.adas`; repo không có chuỗi `com.evcarhud.lane`. App thử bố cục (Layout Lab) là module/app riêng `com.evcarhud.layoutlab` (issue #43), không phải V228 và không phải app record này.
- Build từ HEAD `0f86e61` + thay đổi trên, với `LANE_PLAY_APPLICATION_ID=evcarhud.com`, `LANE_VERSION_CODE=338`:
  - `gradlew.bat testDebugUnitTest --no-daemon`: BUILD SUCCESSFUL, 24 test, 0 fail/error/skip.
  - `gradlew.bat :app:bundleRelease --no-daemon`: BUILD SUCCESSFUL (có lint).
  - Kiểm chứng AAB cuối: `evcarhud.com`, `versionCode=338`, `versionName=0.1.238`; 43 735 453 byte; SHA-256 `A52C0A4D96E4ABC9BACF6F5FAEC55CFBE7E4E57E294F8407E7F27BAA7CD52AF2`; `jarsigner -verify` → jar verified, ký bởi `CN=EVCarHUD Lan test`.
  - Bản sao gửi anh: `C:\Users\KEVIN\Downloads\EVCarHUD-LANE-vc338-evcarhud.com-lan-test.aab` (cùng SHA-256). Các bản sao vc335/vc336/vc337 sai package đã xoá khỏi Downloads.

## 2. Đang dở
- Chưa có `LANE_UPLOAD_*` trên máy build nên bản vc338 **ký lan-test**. Nếu app record `evcarhud.com` đã có upload key, Play sẽ báo lỗi chữ ký ở bước upload tiếp theo. Không ghi khoá/mật khẩu vào repo.

## 3. Bước tiếp theo (AI nhận tiếp làm theo thứ tự)
1. Chủ dự án cung cấp upload key qua biến môi trường (không dán vào chat/Issue), giữ `LANE_VERSION_CODE` lớn hơn bản cao nhất trên Play.
2. Chạy lại `:app:bundleRelease` với đủ 4 biến `LANE_UPLOAD_STORE_FILE/_STORE_PASSWORD/_KEY_ALIAS/_KEY_PASSWORD` và `LANE_PLAY_APPLICATION_ID=evcarhud.com`; xác minh signer không còn là lan-test.
3. Upload vào **Internal testing** của app có package `evcarhud.com`; không đẩy Production khi chưa duyệt thực địa.

## 4. Cách build / test
- Build: `cd android-adas`, `set LANE_PLAY_APPLICATION_ID=evcarhud.com`, `set LANE_VERSION_CODE=338`, `gradlew.bat :app:bundleRelease --no-daemon`.
- Test: `gradlew.bat testDebugUnitTest --no-daemon` (24/24). Chưa có test xe/HUD thật, chưa upload Play.

## 5. Rủi ro / chú ý
- Rủi ro 16 KB (ffmpeg/javacpp/onnxruntime): Play có thể chặn AAB; chưa thử upload.
- `ShareLink.kt` / manifest giữ action `com.evcarhud.adas.NAVIGATE`; app Charge gửi bằng `setPackage("com.evcarhud.adas")` nên **không gọi được** bản `evcarhud.com`. Cần duyệt đổi cả hai đầu nếu muốn giữ luồng dẫn đường từ Charge.
- Không đổi namespace/`applicationId` mặc định; bản cài đè hiện hữu vẫn là `com.evcarhud.adas`.
