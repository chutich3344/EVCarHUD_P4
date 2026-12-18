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
~~Còn mở … tự hiệu chỉnh pitch~~ — đính chính: đo lại pitch chỉ lệch ~0,015 rad, không phải nguyên nhân. Lỗi thật là cự ly theo chân hộp YOLO lệch so với openpilot trên CÙNG một xe (tỉ lệ openpilot/YOLO trung vị 1,19, p75 1,57 ở 06:43), làm xe trước lật O 15 m ↔ Y 8 m.

## Cập nhật 04/12 (2) — sửa theo video (Fusion.kt `decide()`, `Trk`)
1. Xe vừa bị xếp cắt ngang/ngược chiều (`Trk.sideAt`, < 1,5 s) không được làm xe trước trừ khi < 6 m; vận tốc tiếp cận xe trước chặn ở `-(vEgo + 2 m/s)` → hết PHANH giả 06:44:48.
2. Cùng 1 vết vừa đo bằng openpilot (`Trk.oAt`, < 2 s): muốn chuyển sang cự ly YOLO phải ổn định 6 nhịp (~1,2 s). Mỗi vết nhớ tỉ lệ `kOp = openpilot/YOLO` (EMA, kẹp 0,6–2,2, hiệu lực 8 s) để hiệu chỉnh cự ly YOLO khi openpilot mất.
3. Dừng (< 1 m/s): đổi xe trước cần 3 lần, YOLO-only cần 3 lần, bỏ vật > 30 m; bước nhảy cự ly > 2 m phải lặp 3 lần. Sửa lỗi giữ mãi cự ly (`leadSeenAt` bị làm mới cả khi đang giữ → 88 m đứng yên > 2 s): thêm cờ `held`.
4. openpilot chớp mất xe trước xa > 20 m: giữ cự ly 1 s (gần vẫn 0,6 s).

| Video | Nhảy xe trước cũ→mới | Rung đứng yên (m) | Vàng | Vàng <25 km/h | PHANH |
|---|---|---|---|---|---|
| 02/12 19:28 | 31→3 | 0,20→0,03 | 5→5 | 1→0 | 0→0 |
| 02/12 19:40 | 12→1 | 0,22→0,04 | 11→0 | 11→0 | 0→0 |
| 03/12 06:54 | 9→1 | 1,02→0,12 | 11→2 | 10→1 | 0→1 (thật, 06:56:22) |
| 03/12 07:00 | 9→4 | 0,14→0,01 | 23→8 | 15→3 | 0→0 |
| 03/12 07:03 | 4→3 | 0,15→0,01 | 18→5 | 14→3 | 0→0 |
| 04/12 21:46 | 54→16 | 0,20→0,04 | 23→7 | 21→6 | 0→0 |
| 04/12 06:43 | 4→8 | — | 13→2 | 11→1 | 0→0 |
| 04/12 06:46 | 59→26 | 0,32→0,07 | 7→2 | 4→0 | 0→0 |
| 04/12 06:55 | 36→26 | 1,80→0,10 | 23→3 | 23→3 | 0→0 |

Tổng nhảy xe trước 218 → 88. Cột "cũ" 06:43 thấp vì V156 chỉ dùng openpilot (bỏ sót xe máy). Đo bằng harness offline trên video (cùng mô hình/khung hình), chưa phải thử thực địa.
Rủi ro: chuyển sang cự ly YOLO trên cùng xe chậm ~1,2 s (vẫn đổi ngay nếu là vết khác chen vào); giữ 1 s khi openpilot mất xe xa có thể hiện cự ly cũ thêm 0,4 s.
Rollback: revert commit này (chỉ Fusion.kt + tài liệu).

## Cập nhật 04/12 (3) — nhắc giữ khoảng cách theo luật (Kevin chọn phương án A)
- Mức 1 (vàng) vốn là "gần hơn khoảng cách tối thiểu" `Op.safeDist` (TT38/2024: 55/70/100 m trên 60 km/h; dưới 60 km/h 1 giây, tối thiểu 8 m), không kêu; HUD P4 đã có sẵn bảng TT38 và nhãn "TỐI THIỂU N m" khi nhận mức 1 trong gói A1 → không cần sửa firmware/giao thức.
- `Fcw.level()` (chế độ mới): vàng chỉ vì thiếu khoảng cách phải kéo dài liên tục 3 s (mất xe < 1 s không tính lại); vàng do TTC, chen ngang, hạ mức từ đỏ vẫn hiện ngay. Đỏ/PHANH không đổi.
- 9 video: vàng 134→13 (v0 5→0, v3 23→2, n0 23→3, d1 13→0), đỏ/PHANH giữ nguyên (PHANH thật 03/12 06:56:22 còn). Video `gia-lap-khoang-cach-luat-A.mp4`: 06:47 46–51 km/h xe trước 9–13 m → vàng sau 3 s.
- `Fcw.why` (0/1/2) cho gói A1 mở rộng: đặc tả `docs/lane/specs/A1-khoang-cach-luat.md`, chờ bên BLE.
- Chưa có: hệ số mưa/sương mù (chưa có tín hiệu gạt mưa); 55–59 km/h firmware P4 tự hiện "TỐI THIỂU 35 m" trong khi app dùng 1 giây (~16 m) — lệch nhãn nhỏ, sửa ở luồng firmware nếu cần.

## Cập nhật 05/12 — review Codex (8 điểm, đã sửa đến b2efade)
- `Fcw`: giới hạn YOLO-only áp sau bước giữ PHANH 2 s; `Fusion.decide`: `candOk()` dùng chung cho chọn và giữ xe trước; đếm YOLO reset khi chuỗi bị ngắt (`yProp`).
- `Bench`/`MainActivity.benchAi`: hủy từng lần suy luận, cần GPS còn mới (`AdasService.gpsFresh()`), chặn 2 lần đo song song (`Bench.running`).
- `tools/core2d`: Harness truyền `yOnly`; `extract.py` lấy 25 mẫu hidden state liên tiếp 200 ms như app (trước cách 800 ms). Chạy lại extract 9 video: số liệu bảng trên giữ nguyên (chỉ chen ngang 03/12 07:00 8→6).
