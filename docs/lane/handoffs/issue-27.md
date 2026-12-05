# Issue #27 — Android Auto: layout LANE trên màn xe (Claude)

Base: lane/integration 82f8514. Trạng thái: code xong, CHƯA biên dịch (cloud không có Android SDK), chờ build gộp + test xe.

## Làm gì
- `car/LaneCarService.kt`: CarAppService dạng NAVIGATION → `LaneCarScreen` (NavigationTemplate, nút "Chia đôi"/"1 màn") → `CarSurface` (SurfaceCallback). Surface xe → `VirtualDisplay` → `Presentation` chứa `Overlay` + `TileMap` riêng (không lấy view MainActivity). Bố cục giống điện thoại: camera toàn màn + bản đồ góc phải dưới (theo `prefs.showMap`), hoặc chia đôi camera | bản đồ.
- `car/CarBus.kt`: AdasService phát Snap + ảnh xem cho màn xe; `active` = màn xe đang mở.
- `AdasService`: `showing = uiVisible || CarBus.active` thay `uiVisible` ở các chỗ cần giao diện (ảnh xem, VehDet 3D, policy, publishScene, đóng camera). `prevFan` chia 1 ảnh cho cả điện thoại và màn xe. Snap gọi thêm `CarBus.snap`.
- build.gradle: `androidx.car.app:app:1.7.0`. Manifest: service + quyền `NAVIGATION_TEMPLATES`, `ACCESS_SURFACE`, meta-data `automotive_app_desc`, `minCarApiLevel 1`.

## Cài thử trên xe
Android Auto (điện thoại) → Cài đặt → chạm "Phiên bản" 10 lần → ⋮ → Cài đặt nhà phát triển → bật "Nguồn không xác định" → cắm xe → mở launcher Android Auto chọn LANE. Nên mở LANE trên điện thoại trước (Android 14+ có thể chặn bật camera từ nền).

## Giới hạn / chưa làm
- Chưa có cảnh 3D (WebView) trên màn xe; chưa có màn remote riêng trên điện thoại (điện thoại vẫn hiện layout cũ, tắt màn được).
- Mỗi lúc AA chỉ 1 app dẫn đường: mở LANE thì Maps/Waze trên màn xe xuống nền.
- Video khi xe chạy trái chính sách AA (chỉ bản cài ngoài). HostValidator đang ALLOW_ALL (bản thử).

## Test cần
Build biên dịch; DHU hoặc xe thật: hiện ảnh cam + lớp vẽ, chia đôi, tắt màn điện thoại vẫn chạy, rút cáp → camera tự đóng khi AI nghỉ.

## Rollback
Revert commit; xoá service khỏi manifest là đủ tắt.
