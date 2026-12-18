# Issue #27 — Android Auto: layout LANE trên màn xe (Claude)

Base: lane/integration 82f8514. Trạng thái: code xong, CHƯA biên dịch (cloud không có Android SDK), chờ build gộp + test xe.

## Làm gì
- `car/LaneCarService.kt`: CarAppService dạng NAVIGATION → `LaneCarScreen` (NavigationTemplate, nút "Chia đôi"/"1 màn") → `CarSurface` (SurfaceCallback). Surface xe → `VirtualDisplay` → `Presentation` chứa `Overlay` + `TileMap` riêng (không lấy view MainActivity). Bố cục giống điện thoại: camera toàn màn + bản đồ góc phải dưới (theo `prefs.showMap`), hoặc chia đôi camera | bản đồ.
- `car/CarBus.kt`: AdasService phát Snap + ảnh xem cho màn xe; `active` = màn xe đang mở.
- `AdasService`: `showing = uiVisible || CarBus.active` thay `uiVisible` ở các chỗ cần giao diện (ảnh xem, VehDet 3D, policy, publishScene, đóng camera). `prevFan` chia 1 ảnh cho cả điện thoại và màn xe. Snap gọi thêm `CarBus.snap`.
- build.gradle: `androidx.car.app:app:1.7.0`. Manifest: service + quyền `NAVIGATION_TEMPLATES`, `ACCESS_SURFACE`, meta-data `automotive_app_desc`, `minCarApiLevel 1`.

## Bổ sung 05/12 (chiều)
- **VinFast chỉ cho Android Auto khung bên phải** (~1,4:1, trái là thông tin xe): `CarSurface.layoutViews()` chia đôi TRÁI camera 60% | PHẢI bản đồ 40% (Kevin chốt 6/4, ảnh mẫu 05/12), chỉ vẽ trong vùng nhìn thấy (`onVisibleAreaChanged`, chừa thanh menu xe ở dưới); PiP 1 màn tính theo chiều cao.
- **Nguồn dẫn đường** (Cài đặt → Hiển thị, `Prefs.navSrc` auto/lane/waze/gmaps → `WazeNav.pick`): Waze qua Waze Mod (có sẵn), Google Maps qua `car/GmapsNotif.kt` (NotificationListenerService đọc thông báo dẫn đường Maps → `WazeNav.fromMaps`, mã rẽ HLP từ chữ "Rẽ phải/Chếch trái/Quay đầu/Vòng xuyến…"). Không nhúng được hình bản đồ Google/Waze, chỉ bảng rẽ + số liệu. MainActivity: 1 dòng Seg + `gmapsAccess()` (mở quyền đọc thông báo) — **ChatGPT review**.
- Cách đọc thông báo Maps là suy đoán định dạng (title = số mét, text = hướng + tên đường, subText = phút · km · giờ đến); cần log thật để chỉnh.

- Kevin 05/12: thanh trong suốt trên cùng to hơn để biển/số to → `Overlay.uScale` (MỚI, mặc định 1, **ChatGPT review vì Overlay/Digital HUD là phần ChatGPT**): nhân đơn vị u; màn xe đặt 1–1,45 theo tỉ lệ khung camera (780x880 → ~1,4, thanh Digital HUD cao ~98 px vừa ngang 780). Màn xe luôn `split=false` (khung camera là view riêng, cam phủ kín).

## Bố cục mới Kevin chốt 05/12 (tối) — CẢ điện thoại và màn xe
- `car/HudBar.kt`: thanh trên (XE TRƯỚC | biển AI = camera đọc | biển MAP = Waze/GOFA/bản đồ | km/h), chip HUD/GOFA/WAZE dưới ô xe trước, thanh dưới (nhiệt độ pin | nguồn cam | đèn + giây | ◫ ⚙). Màn xe 1 màn có thẻ rẽ nhỏ (WazeNav: Waze/Google Maps).
- `Overlay.bars` (MỚI, mặc định true; **ChatGPT review**): false = không vẽ thanh Digital HUD/drawTop cũ (vẫn vẽ cột biển, cảnh báo, hiệu chỉnh). MainActivity đặt false + thêm HudBar theo khung overlay. Đã gỡ `uScale` làm trước đó.
- `Snap.limCam/limNav/limNavSrc` (AdasService.signSnap) tách biển AI và MAP.
- Màn xe: `CarLayout` (prefs carLayout 64/46/1, carA/carB = cam/map/yt, ytUrl); YouTube = WebView m.youtube.com (chạy cả khi xe đi, Kevin yêu cầu). Chạm màn xe → `onClick` → nút ◫ ⚙ của HudBar.
- Điện thoại: `CarConnection` → popup "Dùng màn hình xe / Sử dụng trên điện thoại"; chọn xe → `car/RemoteActivity` (bố cục, nội dung từng ô, nguồn dẫn đường, link/tìm YouTube). Google không cho app tự mở trên màn xe: lần đầu chạm LANE trong Android Auto.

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
