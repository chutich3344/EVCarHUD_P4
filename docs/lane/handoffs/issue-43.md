# Issue #43 — Layout Lab V1 (chỉ bố cục, dữ liệu giả lập)

Người làm: Claude (phòng Designer, Việc #1) · nhánh `tiem/viec-1-mxs5g600` · base `f747bf864d14` (lane/auto-development).
Claim Việc #3 chồng lấn được điều phối (CEO) cho dừng; Việc #1 là writer duy nhất.

## Phạm vi đã sửa
- MỚI `android-adas/layoutlab/` — app riêng `com.evcarhud.layoutlab` (versionCode 1, 0.1.0-lab), minSdk 26, **không phụ thuộc :app**, không thư viện ngoài (chỉ framework Android + JUnit test).
- `android-adas/settings.gradle.kts`: thêm 1 dòng `include(":layoutlab")`.
- Không đụng `:app`, #42, 3D Map, `tools/autorunner`, firmware.

## Tính năng V1 (theo FINAL OWNER DESIGN APPROVAL)
| Hạng mục | Cách làm |
|---|---|
| Tối đa 2 ô cạnh nhau | `SplitLayout` (left/right/ratio/secondaryOpen). Không có ô thứ 3, không chia lồng. |
| Mặc định bản đồ 100% | `secondaryOpen=false`; nút “Chia 2 ô / Đóng ô phụ”, nút ✕ trên ô phải. |
| Divider dọc kéo liên tục | Kéo tay nắm giữa, hiện “65 / 35” khi kéo; kẹp 30–70% và bề rộng tối thiểu 160dp/ô. Host quá hẹp → tự về 1 ô, có thông báo. |
| Chọn app mỗi ô | Chạm chip tên app ở đỉnh ô → danh sách app GIẢ LẬP (Bản đồ, Google Maps, Waze, VietMap, LANE, Camera, Nhạc). |
| Đổi chỗ | “Đổi ô”: mỗi app giữ bề rộng của nó. |
| 3 preset | Bố cục 1 = bản đồ toàn màn; 2 = Bản đồ 65 / LANE 35; 3 = Bản đồ 50 / Camera 50. **Nhấn giữ** nút để lưu bố cục hiện tại vào preset. |
| PiP giao thông | Tốc độ, Giới hạn tốc độ, Biển báo, Đèn giao thông (đếm ngược), Camera phạt nguội, Cảnh báo va chạm (FCW). Mỗi widget Tắt / Luôn hiện / Tự động (nút “Widget”). Kéo để di chuyển, kéo góc dưới-phải để resize, thả gần mép ≤3% thì dock vào mép. |
| Tọa độ chuẩn hóa + reflow | Lưu theo 0..1 của vùng host; khi vẽ thì kẹp theo tỷ lệ chia/kích thước host hiện tại (kéo divider về chỗ cũ → PiP về chỗ cũ). |
| Vùng bảo vệ | Turn card ở góc trên-trái mỗi ô dẫn đường; PiP bị đẩy ra theo hướng dịch ít nhất. OEM nằm NGOÀI vùng host nên không vẽ OEM giả. |
| Thử host hẹp/rộng | Nút “Host 100% / 78% / 60%” thu vùng app để thử responsive. |
| Chỉnh khi đỗ xe | Nút “● Đỗ xe / ▶ Đang chạy” (giả lập). Khi chạy: khóa kéo PiP, divider, chọn app, preset lưu; bản đồ vẫn kéo xem được; lệnh thoại vẫn dùng được (rảnh tay). |
| Lệnh thoại tiếng Việt (gõ tay) | `VoiceRouter`, có/không dấu. Ví dụ: “tắt đèn đỏ”, “bật đèn giao thông”, “ẩn cam phạt nguội”, “hiện camera phạt nguội”, “luôn hiện biển báo”, “ẩn tất cả”, “thêm Waze”, “mở camera”, “tắt camera”, “bản đồ toàn màn hình”, “đóng ô phụ”, “đổi chỗ”, “tỉ lệ 60 40”, “chia đôi”, “phóng to bản đồ”, “ô phải nghe nhạc”, “bố cục 2”. Lệnh không hiểu → “Chưa hiểu lệnh · không thay đổi”. |
| An toàn | “Ẩn tất cả” chỉ ẩn widget phụ, FCW giữ nguyên. Tắt riêng FCW chỉ ẩn widget; sự kiện FCW vẫn hiện dải cảnh báo đỏ bắt buộc. |
| Không số cũ / số bịa | Sự kiện có TTL; đếm ngược hết là biến mất (không đứng ở 0s). Widget “Luôn hiện” không có dữ liệu → “—”. |
| Nhãn giả lập | Nhãn “GIẢ LẬP · GL = dữ liệu giả lập” cố định; mỗi giá trị có “· GL”; app ghi “Xem trước giả lập · không phải app thật”. Menu “Sự kiện GL” để bắn sự kiện giả. |
| Lưu | SharedPreferences, dạng văn bản có phiên bản (`LabCodec`); dữ liệu hỏng → về mặc định. |

Màu theo app LANE hiện có (nền #0b0e13, chữ #eff5ff, phụ #aab3c0, xanh #48db9b, vàng #f4bf50, đỏ #ff7474). Vẽ thuần Canvas, tick 4 Hz: nhẹ cho máy nhỏ. Nút cao 40dp.

## Kiểm thử (máy build Windows, offline)
- `gradlew.bat :layoutlab:testDebugUnitTest`: **22/22 PASS** (SplitLayout 5, Placement 4, MockFeed 4, VoiceRouter 4, Controller 5).
- Lệnh đã duyệt `gradlew.bat assembleDebug --offline --no-daemon` (cả :app + :layoutlab): BUILD SUCCESSFUL.
- Lệnh đã duyệt `gradlew.bat testDebugUnitTest --offline --no-daemon`: BUILD SUCCESSFUL.
- APK: `android-adas/layoutlab/build/outputs/apk/debug/layoutlab-debug.apk` · 870 185 byte · SHA-256 `426f6276f12be857907bb47f7e521b56b4e1307cec212a74bfdb43d4e8995e72` · ký **debug key** (cài cạnh LANE, không đè).
- **CHƯA** cài lên điện thoại/emulator (emulator dùng chung bị cấm tự quản lý), chưa chụp màn hình, chưa có bằng chứng DHU/Android Auto. Build thành công ≠ test thực địa.

## Giới hạn và Android Auto / Google Play (chưa làm, KHÔNG được hiểu là đã hỗ trợ)
- V1 là app điện thoại. Android Auto chỉ chạy app theo Car App Library với category và template được duyệt (navigation, POI, IoT, weather, media, messaging…); **không** cho vẽ Canvas tự do kiểu 2 ô + PiP kéo thả, **không** nhúng app khác. Layout Lab dạng tự do không đủ điều kiện lên AA. Không được giả category navigation/media để lách.
- Tập con AA có thể thử sau (cần issue riêng, đối chiếu #27/PR #28): màn template (ví dụ ListTemplate/PaneTemplate) hiển thị preset đang chọn + trạng thái widget giả lập, test trên DHU. Muốn vẽ bản đồ (SurfaceCallback) thì app phải thật sự là app dẫn đường → ngoài phạm vi V1.
- Play Internal Testing: cần app record riêng `com.evcarhud.layoutlab`, AAB ký upload key riêng (KHÔNG dùng lan-test.jks hay debug key), versionCode tăng dần, targetSdk 36, data safety form (app không thu dữ liệu, không mạng), privacy policy URL. Chưa tạo AAB vì chưa có upload key và chưa có xác nhận tài khoản/track từ chủ dự án.
- Bước Play Console (khi chủ dự án duyệt): Create app → Internal testing → tạo release → upload AAB (`gradlew.bat :layoutlab:bundleRelease` sau khi cấu hình signing bằng biến môi trường, không commit key) → thêm email tester → chia sẻ link opt-in. Không bao giờ đẩy Production.

## Bổ sung Backend (phòng Dev, Việc #1) — chuẩn bị Play Internal Testing
- `layoutlab/build.gradle.kts`: `versionCode` đọc `LAYOUTLAB_VERSION_CODE` (mặc định 1); signing release đọc upload key RIÊNG từ biến môi trường `LAYOUTLAB_UPLOAD_STORE_FILE` / `LAYOUTLAB_UPLOAD_STORE_PASSWORD` / `LAYOUTLAB_UPLOAD_KEY_ALIAS` / `LAYOUTLAB_UPLOAD_KEY_PASSWORD`. Thiếu biến → release KHÔNG ký. Không commit key/mật khẩu, không dùng lan-test.jks/debug key.
- `LabCodec.sane()`: PiP đọc từ bộ nhớ bị kẹp về 0..1, kích thước dương ≤ giới hạn PiP (dữ liệu hỏng/sửa tay không làm PiP mất khỏi màn hình). +2 test.
- Test: `:layoutlab:testDebugUnitTest` **24/24 PASS**; lệnh đã duyệt `assembleDebug` và `testDebugUnitTest` toàn dự án BUILD SUCCESSFUL. APK debug mới SHA-256 `225b633f34ff961248ae58b4e7d343c3c6705a5eb9fc286d901e0fe250590759`.
- `:layoutlab:bundleRelease --offline` **FAIL** ở `lintVitalAnalyzeRelease`: máy build chưa có `com.android.tools.lint:lint-gradle:31.10.1` trong cache offline (giới hạn môi trường, không phải lỗi code). Bỏ qua lint (`-x lintVitalAnalyzeRelease -x lintVitalReportRelease -x lintVitalRelease`) thì tạo được `layoutlab-release.aab` 660 992 byte, SHA-256 `c5862c82edb6b906ae361cbb3f8335b7cf298ea4984314ccac3dcb480e4b73a8` — **CHƯA KÝ, chỉ chứng minh đường build AAB, không upload được**. Bản upload thật phải chạy online có lint + upload key.

## Bước tiếp theo
1. Chủ dự án cài APK lên điện thoại, thử 3 preset, kéo divider, kéo/resize PiP, gõ lệnh; góp ý visual.
2. Chụp màn hình bằng chứng trên máy thật (khổ hẹp + rộng).
3. Issue riêng: AA template subset + DHU; cấu hình upload key Play (ngoài repo).

## Rollback
Xóa thư mục `android-adas/layoutlab/` và dòng `include(":layoutlab")` trong `android-adas/settings.gradle.kts`. Không ảnh hưởng `:app`.
