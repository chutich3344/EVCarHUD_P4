# Bàn giao Issue #31 — Đọc tin VietMap Live (widget) → HUD

Agent: Claude · base `82f8514` (lane/integration) · ngày 07/12/2026 · trạng thái: chờ review + chờ build gộp, chưa test xe.

## Cách hoạt động
- `VmlWidget.kt` là một `AppWidgetHost` (host id 0x564d4c) sống trong `AdasService`. Người dùng vào Cài đặt › HUD & kết nối › VietMap Live › "Đọc tin VietMap Live (widget)" → hệ thống hỏi cho phép gắn widget `vn.vietmap.live/.homewidget.VMAlertWidgetProvider` (1 lần). Không cần đặt widget ra màn hình chính.
- Khi VML chạy (nền), mỗi lần nó cập nhật widget, hệ thống đẩy RemoteViews sang LANE → đọc chữ theo tên id của VML 3.4.3:
  `current_speed_textview`, `speed_limit_widget_text_view`, trong mỗi ô `{al,h,u,sq,v}_upcoming_alert_{left,right}`: `warning_speed_distance_text_view`, `warning_speed_limit_widget_text_view`, `warning_alert_image`.
- Bản RemoteViews đầu tiên lúc tạo view bị bỏ (cũ, không rõ tuổi). VML im 45 s → coi như mất.
- Icon cảnh báo là ảnh → mã CRC 8 ký tự (16×16, màu 3 bit/kênh). Mã chưa biết lưu PNG ở `Android/data/com.evcarhud.adas/files/vml-icon/<mã>.png` + log `VML icon moi <mã>`. Bảng `VmlWidget.ICON_CODE` (mã → mã cảnh báo HLP 2 camera tốc độ / 3 camera đèn đỏ…) đang rỗng, điền sau khi có log xe thật.
- Tên id lấy từ tài liệu cộng đồng morphe-patches (GPLv3); code Kotlin viết mới, không chép.

## Luồng dữ liệu
- Biển tốc độ: VML là nguồn app dự phòng khi không có Waze/GOFA, áp cùng luật 19/11 (camera ưu tiên; VML đổi số sau camera thì theo VML). `limitSrc = "VML"` → overlay hiện "tối đa · VML".
- HUD: `S1|km/h` nay gửi biển VML khi camera chưa đọc hoặc VML đổi sau camera → firmware hiện tại hiện được ngay (không cần sửa firmware).
- Gói mới `V1|bien|t1|m1|v1|t2|m2|v2` (t: 8 biển sắp tới v=km/h, 2/3 camera, 0 icon chưa biết, `-` trống; `V1|-` hết), gửi khi đổi + 2 s/lần qua `HudLink.sendVml` (hàng ghi có phản hồi riêng). Firmware hiện bỏ qua gói lạ; cần việc firmware riêng để hiện biển sắp tới + 2 cảnh báo (HUD tự bỏ sau 5 s).
- Camera phạt nguội từ VML (khi đã có mã icon 2/3) → `setCam` chỉ khi Waze Mod không nối thẳng.

## Thay đổi
- Mới `VmlWidget.kt`. `AdasService`: biến `vml*`, `onVml`, `pushVml`, `vmlStatus/Bound/Allocate/Save/Discard/Unbind`, sửa `onCreate`, `onDestroy`, `signSnap`, `pushSign`, `tick`. `HudLink`: `vPending`, `sendVml`, `flush`, `stop`. `MainActivity`: mục cài đặt, `vmlAccess`, `vmlDone`, req 11. Manifest `<queries>` `vn.vietmap.live`.

## Kiểm tra / giới hạn
- Chưa biên dịch cục bộ (không có Android SDK trong môi trường); CI PR biên dịch.
- Chưa test thực địa. Chỉ đã đối chiếu với VML 3.4.3; bản khác đổi id thì trạng thái báo "đổi giao diện widget".
- ColorOS có thể chặn VML chạy nền → widget không cập nhật; cần cho VML chạy nền/không tối ưu pin.

## Test xe
1. Cài VML 3.4.3, mở VML. LANE › Cài đặt › VietMap Live › cho phép gắn widget. Trạng thái phải thành "đang nhận · N km/h · biển X".
2. Không mở Waze: biển trên LANE ghi "· VML", HUD hiện cùng số.
3. Log: `VML bien …`, `BIEN VML …`, `VML icon moi …` → gửi log để điền bảng icon.

## Rollback
Revert commit của PR; không có migration dữ liệu (prefs riêng "vml").
