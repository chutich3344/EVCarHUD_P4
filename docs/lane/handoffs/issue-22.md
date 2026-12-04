# Bàn giao Issue #22 — CORE 2D (YOLO + Openpilot Fusion), PR #24

Agent: Claude · Base integration: lane/integration @ 82f8514 (V160 c2aef74 + quy trình Unified) · Nhánh: claude/lane-core2d-v160
Trạng thái: chờ review / CI. Chưa merge, chưa phát hành APK, chưa kiểm nghiệm thực địa.

## Phạm vi
Chi tiết file/hàm: [docs/CORE2D_BAN_GIAO.md](../../CORE2D_BAN_GIAO.md), changelog: mục "CORE 2D" trong [LANE_CORE_CHANGELOG.md](../../LANE_CORE_CHANGELOG.md).
- Claude (theo OWNERSHIP): Fusion.kt, Bench.kt, Op.kt (laneStd/edgeStd), VehDet (chỉ chú thích), tools/core2d.
- File dùng chung (cần ChatGPT review): AdasService.kt — VehDet callback, onFrame (lịch VehDet, reset khi mất hình), rebuildCamGuarded, infer (cặp khung, stale, fusion/FCW), onResult, resetFusion/speedKmh/benchHold, perfLine. Overlay.kt — drawScene/drawSceneIn, drawTracks, fusFresh, drawObjects (nhánh fz). MainActivity.kt — menu Kỹ thuật, benchAi, report2d.
- Không đụng: MirrorCam/CamSource, HudLink/BLE T1/T2, TLight, drawDigital/Digital HUD, firmware, workflow.

## Xử lý review ChatGPT (PR #24, 03/12)
1. Canvas clip: clipOutRect quanh xe nằm trong drawScene, nay drawScene tự save()/restoreToCount() (try/finally) → vùng cắt chỉ áp cho lớp vạch/đường đi, không lọt sang drawObjects / Digital HUD / biển / đèn.
2. Reset khi đổi nguồn / nối lại: resetFusion() thay mới Fusion + Fcw, xoá lastFus/wide, đặt aiEpoch. Gọi ở rebuildCamGuarded (switchCam, restartCam) và onFrame khi mất hình > 1,5 s. Kết quả YOLO có khung trước aiEpoch bị bỏ (kiểm cả trong khoá); infer có wall < aiEpoch bị bỏ trước khi vào Fusion/FCW.
3. Tuổi kết quả lúc dùng: Fusion.Res thêm at/detAt (elapsedRealtime). Overlay fusFresh() tính tuổi LÚC VẼ (YOLO ≤ 700 ms và decide ≤ 700 ms) thay vì detAge đóng băng. onResult nhận frameAt (elapsedRealtime = lúc tính xong − tuổi khung) và coi là quá hạn nếu > STALE_MS, hoặc trước aiEpoch → xe trước/TTC/mức cảnh báo = rỗng/0 cho cả màn hình lẫn gói A1 HUD; Snap.fz chỉ gắn khi còn mới. Miền đồng hồ: lastFrameAt, VehDet frameAt, wall, Res.at/detAt đều elapsedRealtime; frameAge() dùng ts cam nếu lệch < 5 s, ngược lại dùng lúc nhận.
4. Bench: từ chối khi > 3 km/h; trong lúc đo benchHold tạm dừng openpilot + YOLO xe; abort khi > 5 km/h (Bench.Aborted), finally luôn trả lại.

## Kiểm thử
- Biên dịch cục bộ toàn bộ adas/*.kt (kotlinc 2.0.21 + android-all-14 + onnxruntime 1.20): OK.
- Replay 5 video Record 02–03/12 (tools/core2d): số liệu như PR (logic Fusion không đổi ở lần sửa review).
- CI: PR vào lane/integration (không [skip ci]).
- Thực địa: PENDING.

## Rủi ro / rollback
- Reset khi mất hình > 1,5 s xoá vết → xe trước hiện lại sau ~2 lần YOLO (~0,5–1 s).
- Rollback: revert merge PR #24; muốn giữ Fusion nhưng FCW như V156: Fcw(legacy = true).

## Bước tiếp
Owner test thực địa (#23). Claude tiếp #22: đèn giao thông trên clip Record + log 03/12.

## Cập nhật 04/12 — chạy thêm 4 video Record 04/12 (3 sáng 06:43/06:46/06:55, 1 tối 21:46)
| Video | Nhảy xe trước cũ→mới | Rung cự ly đứng yên (m) | Vàng cũ→mới | Vàng <25 km/h | PHANH |
|---|---|---|---|---|---|
| tối 21:46 | 54→19 | 0,20→0,04 | 23→7 | 21→6 | 0→0 |
| sáng 06:43 | 4→12 | — | 13→4 | 11→2 | 0→0 (trước sửa: 0→1 giả) |
| sáng 06:46 | 59→31 | 0,32→0,17 | 7→2 | 4→0 | 0→0 |
| sáng 06:55 | 36→33 | 1,80→1,02 | 23→6 | 23→6 | 0→0 |
Sửa: `Fcw.level(..., yOnly)` — xe trước chỉ từ YOLO (openpilot không xác nhận) không được lên đỏ/PHANH, tối đa vàng. Lý do: giao lộ 06:44:48, YOLO đọc xe máy ~20 m thành 7–8 m (cự ly từ chân hộp sai khi đường dốc/giao lộ/pitch lệch) → PHANH giả. Chạy lại 5 video 02–03/12: không đổi, PHANH thật 06:56:22 (nguồn F) vẫn còn.
Còn mở: cự ly YOLO-only vẫn sai ở giao lộ (chỉ hạ mức cảnh báo); clip 06:55 rung đứng yên 1,0 m; 06:43 nhảy xe trước tăng do bắt thêm xe máy openpilot bỏ sót. Hướng tiếp: tự hiệu chỉnh pitch (dPitch ước lượng +0,05 rad trên clip sáng).
