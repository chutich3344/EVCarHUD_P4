# Issue #33 — Bản đồ 3D evcarhud-3d-map thay TileMap trong ô bản đồ (Claude)

Base: `claude/project-thread-8stubg` e2e51e4 (PR #28: bố cục 6/4 + màn xe Android Auto, chưa vào lane/integration). Nhánh: `claude/project-thread-nem7md`.
Trạng thái: code xong, CHƯA biên dịch (cloud không có Android SDK), chờ build gộp + test xe. Chủ dự án duyệt giả lập 07/12/2026.

## Làm gì
- Repo bản đồ (chutich3344/evcarhud-3d-map PR #1): chế độ nhúng `index.html?embed=1` — ẩn toàn bộ giao diện riêng, không tự lấy GPS/TTS/Overpass/GitHub; `window.LANE.pos(lat, lon, hướng, kmh, mRẽ)`, `route({c:[[lon,lat]..], d:[lon,lat], k})`, `pad(trên, dưới)` (px CSS), `theme('dark'|'light')`, `view3d(bool)`; tự bỏ đoạn tuyến đã đi; báo `LaneAndroid.ready()` / `err(msg)`. MapLibre 4.7.1 đóng gói trong `www/lib`.
- `assets/map3d/`: bản chép `www/` của repo bản đồ (commit ghi ở `assets/map3d/VERSION`). Cập nhật bằng `android-adas/tools/sync-map3d.sh [nhánh|commit]`.
- `map3d/Map3DView.kt` (MỚI): WebView tải `file:///android_asset/map3d/index.html?embed=1`; `follow(tileMap)` chép vị trí/kích thước/ẩn-hiện của TileMap mỗi khung (OnPreDraw), ẩn thì `onPause()`; `pos()` tối đa 2 lần/giây (trang tự nội suy easeTo 1 s); `syncRoute()` gửi tuyến Route.kt khi đổi tuyến/đích; lỗi → `failed` → TileMap vẽ 2D, tải lại sau 60 s.
- `Pips.kt` TileMap: `under` (Map3DView nằm dưới). Khi `under.usable` và có GPS: không vẽ nền/ô ảnh/vạch/mũi tên (không tải ô), vẫn vẽ bảng rẽ, thanh dưới, chip, khung; báo trang chừa chỗ bảng rẽ/thanh dưới (`pad`), bo góc, ngày/đêm (theo công tắc tự sáng/tối cũ).
- `Prefs.map3d` (mặc định BẬT). `MainActivity.setMap3d()` + dòng Cài đặt → Hiển thị "Bản đồ 3D (MapLibre)". `car/LaneCarService.setMap3d()` cho màn xe (nghe prefs `map3d`).

## Không đụng
Camera Engine, MirrorCam/cam gương, Overlay/HudLink/BLE, AdasService, Route.kt, gói D1/HUD.

## Giới hạn
- Nền OpenFreeMap + chữ cần mạng; mất mạng → 2D cũ (ô ảnh đã cache vẫn hiện).
- Dẫn đường Waze (WazeNav, không có hình tuyến): ở 3D không vẽ đoạn xanh tạm (PA3) — chỉ bảng rẽ + xe trên bản đồ.
- Không nhận chạm (TileMap ở trên nhận kéo PiP như cũ); không xoay/zoom tay.
- WebView MapLibre nặng hơn TileMap: cần đo nhiệt khi chạy cùng cam + YOLO + 3D; tắt bằng công tắc.
- Sau khi PR #1 repo bản đồ merge: chạy `sync-map3d.sh main` để assets trỏ đúng commit main.

## Test cần
Biên dịch; điện thoại: chia đôi 6/4 + PiP góc, dẫn đường từ app Charge/link (vạch tuyến 3D, bảng rẽ, thanh dưới ngang mép), tắt mạng → về 2D, bật lại → 3D sau ≤60 s; màn xe Android Auto ô 40%; đo nhiệt 20 phút.

## Rollback
Tắt công tắc (prefs `map3d=false`) hoặc revert commit; TileMap không đổi hành vi khi `under == null`.
