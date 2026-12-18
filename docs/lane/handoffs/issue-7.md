# Bàn giao Issue #7 — AAB app thử bố cục cho Play + MCP Serena
AI đang giữ: OpenCode (agent) · Nhánh: `tiem/viec-7-mxsn1jzz` · Cập nhật: 18/12/2026

## 1. Đã làm
- Ngoài repo: sửa `C:\Users\KEVIN\.config\opencode\opencode.json`, thêm `--python 3.13` và `"protocol": "2026-07-28"` cho MCP `serena`. `opencode mcp list` báo `serena connected`.
- **Đính chính theo Reviewer (Tí):** các bản vc335–vc338 trước đó là app LANE (`app/`, ký `lan-test.jks`), **gửi nhầm**; việc #7 cần AAB của **app thử bố cục Layout Lab** (`android-adas/layoutlab/`).
- Đã bỏ toàn bộ thay đổi ngoài phạm vi ở `:app`: `app/build.gradle.kts` về nguyên trạng `0f86e61`, không còn `LANE_PLAY_APPLICATION_ID`.
- Chạy `:layoutlab:testDebugUnitTest`: **24/24 PASS**; `:layoutlab:bundleRelease` với `LAYOUTLAB_VERSION_CODE=2`: **BUILD SUCCESSFUL**.
  - AAB thử đường build (chưa ký, **không upload được**): `layoutlab/build/outputs/bundle/release/layoutlab-release.aab`, 660 992 byte, SHA-256 `DFD13547B9F2E1918DB065D56176409F628CBA1E04C44DC3562F9D949C4DB7AD`.
  - Kiểm chứng bên trong: package `com.evcarhud.layoutlab`, versionCode `2`, có `com.evcarhud.layoutlab.LabActivity` trong `base/dex/classes.dex`; `jarsigner -verify` báo **jar is unsigned**.
  - LANE `:app` vẫn 24/24 test đạt (XML có sẵn), không đụng mã.
- Đã xoá bản sao sai `EVCarHUD-LANE-vc338-evcarhud.com-lan-test.aab` khỏi Downloads để không upload nhầm.

## 2. Đang dở
- Máy build **không có** 4 biến `LAYOUTLAB_UPLOAD_STORE_FILE/_STORE_PASSWORD/_KEY_ALIAS/_KEY_PASSWORD`. Trong máy chỉ có `lan-test.jks` (bị cấm dùng cho Play). Theo `layoutlab/build.gradle.kts:19-45`, thiếu biến → release không ký, nên chưa có bản Layout Lab đủ điều kiện upload.
- Chưa xác minh dấu vân tay chứng thư với upload key trên Play Console; chưa upload bản nào.

## 3. Bước tiếp theo (AI nhận tiếp làm theo thứ tự)
1. Chủ dự án cung cấp upload key Layout Lab qua **biến môi trường** (không dán vào chat/Issue/repo) và chốt package đúng của app record: Play từng báo `evcarhud.com`, còn mặc định Layout Lab là `com.evcarhud.layoutlab`. Không đổi `applicationId` khi chưa chốt.
2. Đặt `LAYOUTLAB_VERSION_CODE` lớn hơn bản cao nhất trên Play, đủ 4 biến `LAYOUTLAB_UPLOAD_*`, chạy `gradlew.bat :layoutlab:bundleRelease --no-daemon`. Thiếu biến phải DỪNG, không rơi về khoá khác.
3. Kiểm tra manifest có `LabActivity`, `keytool -printcert -jarfile <aab>` khớp dấu vân tay upload key trên Play; `jarsigner -verify` phải có signer đúng (không phải `CN=EVCarHUD Lan test`).
4. Upload vào **Internal testing** của app record đã chốt; không đẩy Production. Nếu Play báo lỗi gốc khác (vd 16 KB), quay lại Issue với log cụ thể.

## 4. Cách build / test
- Test: `cd android-adas`, `gradlew.bat :layoutlab:testDebugUnitTest --no-daemon` (24/24).
- Build AAB đã ký: `set LAYOUTLAB_VERSION_CODE=<n>`, set 4 biến `LAYOUTLAB_UPLOAD_*`, `gradlew.bat :layoutlab:bundleRelease --no-daemon`.
- Không dùng `--offline` cho bước này nếu cache thiếu `lint-gradle` (đã ghi trong issue #43).

## 5. Rủi ro / chú ý
- AAB không ký hiện tại chỉ chứng minh đường build; Play sẽ từ chối nếu upload.
- `app/build.gradle.kts` thuộc ChatGPT theo OWNERSHIP; phiên này chỉ trả về nguyên trạng, không sửa thêm.
- Không ghi khoá/mật khẩu vào repo, docs, log hay Issue. Repo đang public.
