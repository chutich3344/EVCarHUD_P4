# Bảng package Play — nguồn duy nhất khi build AAB

Chốt bởi chủ dự án ngày 18/12/2026. Trước khi build hoặc upload, AI phải đối chiếu bảng này: không đoán tên gói, không dùng biến override để đổi `applicationId`.

| App record Play | Package (`applicationId`) | Module Gradle | Biến ký upload | Lệnh build AAB | Ghi chú |
|---|---|---|---|---|---|
| LANE chính | `com.evcarhud.adas` | `:app` | `LANE_UPLOAD_STORE_FILE`, `LANE_UPLOAD_STORE_PASSWORD`, `LANE_UPLOAD_KEY_ALIAS`, `LANE_UPLOAD_KEY_PASSWORD` | `gradlew.bat :app:bundleRelease` | Bản cài đè hiện hữu; không đụng khi làm việc #7 |
| App thử bố cục (Layout Lab) | `com.evcarhud.lab` | `:layoutlab` | `LAYOUTLAB_UPLOAD_STORE_FILE`, `LAYOUTLAB_UPLOAD_STORE_PASSWORD`, `LAYOUTLAB_UPLOAD_KEY_ALIAS`, `LAYOUTLAB_UPLOAD_KEY_PASSWORD` | `gradlew.bat :layoutlab:bundleRelease` | Chủ dự án chốt `com.evcarhud.lab` thay vì `com.evcarhud.layoutlab`; namespace Kotlin giữ nguyên `com.evcarhud.layoutlab` |

## Nguyên tắc chống nhầm
1. Mỗi app một module, một package, một bộ biến ký. Không build `:app` cho việc của Layout Lab và ngược lại.
2. Thiếu một trong 4 biến ký thì DỪNG; không rơi về `lan-test.jks` hay debug key.
3. Tên file gửi anh: `<app>-<package>-vc<code>.aab`; Downloads chỉ giữ đúng một bản chờ upload.
4. Sau build: soi `base/manifest/AndroidManifest.xml` trong AAB và chạy `keytool -printcert -jarfile` để khớp package + dấu vân tay trước khi upload.
5. Chỉ cập nhật bảng này khi chủ dự án chốt package mới; mọi bàn giao phải dẫn về đây.
