# Layout Lab V1 (issue #43)

App Android **riêng** để thử bố cục LANE, tách khỏi `:app`. Mọi dữ liệu là **giả lập** (gắn nhãn GL trên màn hình).

## Có gì trong V1

- Tối đa 2 ô cạnh nhau + divider dọc kéo liên tục (30-70%, tối thiểu 160dp/ô). Mặc định: bản đồ toàn màn hình.
- Đóng/mở ô phụ, chọn app giả lập cho từng ô (Bản đồ, Google Maps, Waze, VietMap, LANE, Camera, Nhạc), đổi ô, 3 preset (nhấn giữ nút preset để lưu bố cục hiện tại).
- 6 PiP giả lập: Tốc độ, Giới hạn tốc độ, Biển báo, Đèn giao thông, Camera phạt nguội, FCW. Mỗi PiP: Tắt / Luôn hiện / Tự động; kéo để di chuyển, kéo góc để đổi cỡ, kéo sát mép để dock. Vị trí lưu theo tọa độ chuẩn hóa 0..1.
- Nút giả lập `Đỗ xe / Đang chạy`: khi đang chạy thì khóa kéo/chỉnh bố cục (lệnh gõ vẫn dùng được).
- Lệnh gõ tiếng Việt (có/không dấu), ví dụ: `chia đôi`, `bản đồ toàn màn hình`, `đổi chỗ`, `tỉ lệ 60 40`, `tắt đèn đỏ`, `ẩn cam phạt nguội`, `bật tất cả`, `bố cục 2`. Lệnh không hiểu thì không thay đổi gì.
- An toàn: `ẩn tất cả` chỉ tắt widget phụ, không tắt cảnh báo FCW. Đèn đếm ngược hết giờ thì biến mất (không giữ số cũ).

## Không có trong V1

- Không nhúng app thật, không camera/AI thật, không SDK dẫn đường/bản đồ thật, không dữ liệu giao thông thật.
- Không phải màn Android Auto template tự do (AA chỉ cho template được duyệt). Layout kéo thả này chỉ chạy như app điện thoại xem trước.
- Chưa test máy thật/DHU, chưa có AAB/Play upload key.

## Build / test (từ `android-adas`)

```bat
gradlew.bat :layoutlab:testDebugUnitTest --offline --no-daemon
gradlew.bat :layoutlab:assembleDebug --offline --no-daemon
```

APK debug: `layoutlab/build/outputs/apk/debug/layoutlab-debug.apk` (ký debug, cài cạnh LANE).
