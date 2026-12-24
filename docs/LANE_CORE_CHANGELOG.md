# EVCarHUD LANE CORE — nhật ký kỹ thuật

Cập nhật 03/12/2026. Nhánh riêng `chatgpt/lane-core`; không thay đổi nhánh Claude.

## V156 — build thành công
- Commit APK: `8b3a2144b0ce5280b74b434203015227d38df9f4`.
- CI run 46982646919, success. APK: [lan-core-0.1.156-20261203.apk](https://github.com/chutich3344/EVCarHUD_P4/releases/download/app-lan-core-thu/lan-core-0.1.156-20261203.apk). Tag thử nghiệm được thay thế khi phát hành bản mới.
- V155 lỗi biên dịch Kotlin ở Overlay.kt: distinct trên String. V156 chuyển thành toList trước distinct.
- Overlay.kt: Digital Minimal HUD toàn màn hình, khoảng cách trái, cụm đèn giữa, biển tốc độ và tốc độ phải cùng chiều cao, mũi tên nét bo, TTC khi cảnh báo mức >=2. Chế độ chia màn và hiệu chỉnh giữ giao diện cũ.
- TLight.kt: quét ngày và đêm, ROI ngang 12–88%, vùng đêm cao 58%, ngưỡng chiều cao đèn đêm 1,8% ảnh; cho phép zoom đêm khi đang chạy và chưa thấy đèn đủ lớn. Ngưỡng khóa đèn 0,30, bắt mới 0,35; ưu tiên đèn không phải mũi tên; không đưa bảng số độc lập vào danh sách đèn. Mũi tên xanh xác nhận qua hai lần quét, chỉ hiển thị tín hiệu quan sát, không kết luận quyền đi của làn mình.
- AdasService.kt: chu kỳ yêu cầu 300/500/850 ms tương ứng dưới 3/35/50 km/h, còn phụ thuộc nhiệt, tải và thời gian inference. Giữ đèn 3,5 s khi dừng, 2 s khi chạy. Log DENQ cả khi không có kết quả. Không phát chuông được đi khi chưa xác định làn. Kiểm tra độ mới khung khi gửi HUD. Giữ giảm tải Openpilot khi dừng đỏ/vàng.
- Kế thừa Camera Engine V154: bỏ grab thừa, mailbox khung mới nhất, đo decode/delivery/drop/queue/work/grab; chưa xác nhận giảm trễ trên xe.
- Chưa đổi firmware HUD P4 để truyền nhiều hướng; chưa xác thực liên kết đèn với làn hoặc bảng đếm riêng từng hướng. Chưa kiểm nghiệm hình ảnh thực địa V156. Không coi build thành công là chứng nhận ADAS.

## V154
Commit `4829eebf8510233f8f53dcde143ef5309946776d`, CI 46899032393 thành công. Tách xử lý camera, bỏ vòng grab thừa; giữ Wi-Fi manager và checklist V153.

## V153 — đối chứng
Commit `e443919868d4fab03bdb49ccac353cd6810e8dc3`. Checklist khởi động, progress bar, dual STA không được thiết bị báo hỗ trợ. Log 02/12 19:00–20:38 không có DENQ, 32 dòng camera phạt nguội đèn đỏ không phải nhận diện tín hiệu. Người dùng báo trễ 3–4 s, 1080p giật, 720p còn trễ.

## Checklist test V156
- Kết nối 70mai lần đầu/lần hai; test 720p trước, 1080p sau; đo trễ bằng đồng hồ vật lý đồng thời với màn hình, không suy từ FPS.
- Đèn ngày/đêm; đèn nhỏ từ xa; đỏ/vàng/xanh; có số/không số; đỏ + mũi tên xanh trái/thẳng/phải; nhiều cụm; không ghép số sai.
- Dừng đỏ: theo dõi DENQ và tần suất thực; khôi phục Openpilot khi chạy; không suy diễn hướng được đi.
- Mất camera: xóa tín hiệu quá hạn. Kiểm tra giao diện ngang, biển tốc độ và cụm đèn cùng chiều cao, không che đường.
- 3D tiếp tục ẩn. Chỉ test quan sát, không dựa vào ứng dụng để quyết định lái xe.

## V157 — thay đổi thử nghiệm 03/12
- 70mai /12 UDP: buffer 256 KiB, max_delay 50ms, reorder 16; tự luân phiên cấu hình V156 khi phiên kết thúc. Không đổi Sinjet. PTS drift tương đối, phát hiện đọc treo và timestamp đứng, register lại khi phiên lỗi. Chưa xác minh giảm delay thực tế.
- Preview: giới hạn một callback main đang chờ, bỏ callback quá 250ms, đo convert/mainWait.
- Traffic Light: màu độc lập OCR, không mượn số cụm khác, ba lần đọc hợp logic, đủ kích thước vùng LED, mất/nhảy số thì ẩn. Cho phép ứng viên mũi tên chưa xác định màu tham gia khóa đèn tròn. Giữ xác nhận xanh 3 lần.
- UI fallback DỪNG/CHẬM/ĐÈN XANH; tránh CAM đè tốc độ. T1 giữ nguyên, chưa T2; 3D vẫn ẩn.
- Chưa kiểm nghiệm thực địa; không dùng để quyết định lái xe.

## CORE integration after V158
Selective port from Claude ede5278: shape templates, bloom handling, night OCR disabled, width-weighted lamp selection, T1+T2 paired BLE transmission. Retain CORE spatial lock, conservative countdown, camera/preview/UI. T1 never converts red to green based on arrow. T2 directions observed, not ego-lane permission. Python scripts copied as upstream reference, not validated against CORE. No firmware edits or field verification.

## Smart Camera / traffic trial after V160 (04/12)
- Startup opens saved source without mandatory system-check modal (manual check remains in settings). Same saved source/profile no longer forces restart; explicit new credentials/resolution/transport still restart. No changes to Wi-Fi protocol or Sinjet decoder.
- Clear traffic lock on camera rebuild. Stopped traffic scan interval 250ms baseline, zoom permitted while stationary if thermals allow. Night ROI 62%, cautious dominant-color bloom exception, same temporal color confirmation. No night OCR, T1/T2 unchanged.
- MediaCodec / separate decoder and voice alerts deferred; actual video latency and detection quality require vehicle test. No firmware change.

## Hybrid Tracking trial after V163
Geometry-first multi-ID association inspired by ByteTrack (not full ByteTrack/Kalman). Lower detector threshold for association, new IDs require >=0.35; main signal confirmation remains 2/3 independent scans on same ID. Clear contradictory color while confirming; short missing detection hold. RGB halo supplement for high confidence night detections. Track counts/IDs in DENQ. No ROI-only tracking or new model, no replay parity or field validation; Wi-Fi, decoder, T1/T2 unchanged.

## V164 follow-up camera and traffic stabilization trial
Verify encrypted persisted profile by readback; do not report success for superseded pending profile. Explicit same-source selection distinguishes recent frame from requested-open state, allows restart after 30s without fresh frames. 70mai only renew network request on lost and keep registration on healthy network with prior frames; trial shorter FFmpeg probe in low profile with compat fallback. Traffic track retention 3s, matched low confidence 0.25, red/yellow hold capped at 2.2s, green 0.7s; stricter L/R arrow shape. Neutral fullscreen traffic labels. No ROI-only tracking yet, no MediaCodec, no absolute delay measurement; no Openpilot or P4 changes. Requires real replay and device tests.

## Dual Detection diagnostic trial
Coarse RGB/HSV-color connected components propose a secondary YOLO crop when no strong detector candidate, every other eligible scan; blob alone cannot emit a lamp. Daylight filter exception requires strong YOLO confidence, dominant color, and luminance. DENQ logs raw/fused/blob/NMS/small/colorReject/OCR/lit counts. No camera or Openpilot changes. Not yet replayed or benchmarked on device; measure additional inference cost and false positives.

## 70MAI LOW LATENCY ENGINE (Claude, nhánh claude/70mai-low-latency, chưa tích hợp)
Engine riêng `Mai70Cam` cho 70mai: FFmpeg chỉ demux RTSP UDP /livestream/12 → MediaCodec phần cứng low-latency → ImageReader khung mới nhất; FFmpeg cũ (MirrorCam) làm dự phòng tự động. Một phiên NetworkCallback, chỉ mở lại khi mất gói/khung thật, log MAI70 (mở luồng, khung đầu, giải mã, onFrame, nối lại, PTS drift). Nhớ cam đã từng lên hình → không bắt chọn lại. Sinjet, TLight, AI, Overlay, Openpilot, T1/T2 không đổi. Phân tích APK hãng + rủi ro + tích hợp: docs/70MAI_LOW_LATENCY.md. Chưa test xe.

## CORE integration V168 trial
Import V167 engine from PR25, retain CORE workflow/release. 70mai timeout notification instead of password modal; initial scan auto-select only one 70mai-prefixed AP, default password on first setup, manual settings remain. Renew hidden network request on loss, log profile verification. Traffic color trial expands chroma recovery to daylight, allows lower luminance only with detector confidence and dominant color; no standalone color output, no change to confirmation. Not replay validated; no measured absolute latency. Android system approval may remain. Sinjet and Openpilot unchanged.

## Recovery after V177 crash
Restore V166 AdasService (MirrorCam/FFmpeg for 70mai), remove MediaCodec settings entry and automatic AP selection; require actual profile rather than everOk bypass. Keep nonblocking 70mai failure notification, existing saved-profile readback and V177 TLight changes. Mai70Cam source retained but not instantiated. No crash trace yet; isolation build, not confirmed root cause. Openpilot/Sinjet unchanged.

## V179 trial — look ahead and reconnect stability
Based on V178 morning logs 07:24–07:59 and screenshot timestamps. Traffic scan up to 70km/h, shorter moving cadence, wider detector and zoom region, slightly wider geometry association and one short missed scan tolerated before confirmation resets. Keep 3 green observations, no standalone color output, add narrow red/white no-entry pattern veto (not full sign fusion); log signReject and transitions with candidate diagnostics. Green freshness limited to 700ms, other colors 2s on HUD/UI. 70mai FFmpeg retained; restore longer probe to avoid invalid reported fps=90000; shorten retry backoff for 70mai and exit wait on callback loss. No decoder replacement, no absolute latency improvement claimed, no replay or device validation. Openpilot/Sinjet untouched except shared callback visibility and wait guard. Experimental, never use as braking or proceed authority.

## V180 — diagnostic sharing + battery temperature overlay
V179 camera/AI unchanged. Direct Android SEND intent to installed Google Drive using read-only FileProvider cache URI; generic chooser fallback if Drive absent, original SAF export retained. Drive account/folder confirmation and upload status handled by Drive; no automatic upload, OAuth token or embedded credentials. Bottom-left translucent battery temperature display from existing Snap.batt/thermal, old draggable TempPip hidden; skip when map overlaps. No CPU sensor claim. Build and device validation pending.

## V183 — Digital HUD layout and AA USB compatibility guide
V182 base. Compact distance, separate equal square AI sign/nav limit/current speed, bottom temperature/source, digital layout in 60:40 internal map split. AA guide only: parked coexistence test using official Android Auto, no projection/remote touch bridge or Shizuku. No YOLO merge (unconfirmed source), no thermal algorithm change. Existing camera/AI/HUD retained. Device verification pending.

## Flat transparent UI revision (after V196)
Continuous camera gradient, fixed top brand/distance/AI/nav/current speed. Bottom aligned 14% with temperature/source/traffic signal/arrows and controls. Flat split 63:37 from reference, no white rounded border, GPS title fit, real navigation remaining time/distance footer. Existing AI/camera/FCW/HUD retained; no external app embedding or AA projection. Device verification pending.

## Claude — sửa ghép đèn giữa các lần quét (05/12, sau V197)
- Log xe 05/12 14:58–15:47 (lan-core 0.1.197, Drive LANE_DIAGNOSTICS): ~22 lần "chọn" màu, đèn chỉ HIỆN 1 lần (15:14 đỏ).
  Nguyên nhân: `Track.assoc` đòi tỉ lệ cỡ hộp >= 0,5 và tâm lệch <= 0,55 bề ngang; đèn xa 1–2% khung to dần và trôi 2–3 bề ngang
  giữa 2 lần quét (~1 s khi máy nóng mức 1) → mỗi lần quét thành ID mới, `pendingId` đổi nên `candN` về 0, không đủ 2–3 lần khớp.
  Ngoài ra hụt 1 lần quét (>1 s) cũng xoá đếm xác nhận.
- Sửa (chỉ TLight.Track): Node nhớ màu; thêm nhánh ghép nới (cỡ >= 0,4, tâm <= max(2,5 bề ngang, 4% khung) ngang, <= max(1,5 bề cao, 3%) dọc)
  CHỈ khi cùng màu, điểm thấp hơn ghép IoU/gần để không cướp vết khác. Hụt quét chưa xoá đếm trong 2 s (trước 1 s), đổi ID sau 2,5 s.
  Không đổi số lần xác nhận (đỏ/vàng 2, xanh 3), ngưỡng màu, giữ thẻ, T1/T2, Camera, Overlay.
- Chạy lại trên log bằng android-adas/tools/tlreplay: đèn đỏ 15:14 hiện sớm hơn 3 s (4 → 6 lần quét hiện); các lần còn lại là
  thấy đèn 1 lần lẻ (colorReject ~90% hộp sau NMS, quét ~1/s) nên chưa hiện — cần video 70mai để sửa phần màu. Chưa test xe.
- Ô MAP (biển Waze/GOFA) trên Digital HUD: bỏ hết hạn 30 s tính từ lúc ĐỔI số (`navLimAt`). HUD P4 (ble_link.c C1) và Waze Data API chỉ gửi khi đổi,
  nên ô MAP tắt sau 30 s dù GOFA vẫn có biển (log 05/12: BIEN HUD 60 lúc 15:14:53 → ô trống 15:15:23–15:28:30). Ô giữ theo kết nối nguồn
  (hudOk/Waze ok), nguồn gửi 0 thì xoá. AdasService (dùng chung): chỉ 1 dòng trong hàm dựng Snap, cần ChatGPT review.
- Cài đặt: dòng "Kêu khi vượt tốc độ" (4 nút + nhãn MỚI) bị ép cột chữ, nhãn MỚI bóp thành sọc dọc → giữ hàng nút NGANG HÀNG tiêu đề (chủ dự án chọn), tiêu đề có weight trong hàng wrap (chỉ tiêu đề co/xuống dòng), MỚI 1 dòng giữ cỡ, 4 nút đệm 15 thay 20 (SettingsView, UI ChatGPT, cần review).
- Log: thêm dòng `AI TU KIEM <cài đặt> -> <backend> · <kết quả tự kiểm NPU>` khi nạp mô hình (trước chỉ xem được trong Kỹ thuật → Số liệu AI).
- Cài đặt gọn (chủ dự án yêu cầu bỏ mục chưa làm/hoãn): ẩn "Mẫu xe 3D của mình" (3D đang ẩn, nút 3D GONE) và "Android Auto – kiểm tra USB" (chỉ là hướng dẫn, LANE chưa có màn Android Auto). Giữ nguyên hàm egoModelDialog()/aaGuide() để bật lại.
- Ẩn mục Cài đặt "Dẫn đường" (vạch tuyến PiP, khoá HERE) theo chủ dự án; chỉ hiện khi đang dẫn (còn nút Kết thúc). Code Route/ShareLink giữ nguyên.
- Đèn: giàn nhiều bóng cùng hướng — màu có >= 2 bóng và nhiều hơn hẳn màu khác thắng khi chọn màu chính (ảnh 05/12 tối: giàn 3 đèn XANH 56 s, 1 đèn ĐỎ nhỏ lệch trái → app báo DỪNG). Log 0.1.198 (nhánh Android Auto, TLight V160 cũ) chạy lại: chỉ 1/203 lần quét đổi R→G, không làm hỏng lần nào.
## Issue #31 — VietMap Live widget (07/12/2026, Claude)
- VmlWidget.kt: AppWidgetHost đọc widget VML 3.4.3 (tốc độ, biển, 2 ô cảnh báo: biển sắp tới + khoảng cách hoặc icon). Không SPP.
- AdasService: VML là nguồn biển dự phòng sau Waze/GOFA theo luật 19/11; S1 gửi biển VML; gói V1 mới qua HudLink.sendVml.
- Chưa build, chưa test xe; firmware chưa hiện V1. Chi tiết docs/lane/handoffs/issue-31.md.
## CORE 2D (Claude) trên nền V160 c2aef74 — nhánh claude/lane-core2d-v160
Chỉ thay đổi phần AI Vision (YOLO xe + Openpilot + hợp nhất). Không đổi Camera Engine (MirrorCam/CamSource), Digital HUD, BLE/HudLink, TLight; 3D vẫn ẩn. Chưa phát hành APK riêng (commit [skip ci]); chờ ChatGPT/CORE tích hợp.
- `Fusion.kt` (mới): ByteTrack-lite cho xe/xe máy/tải/buýt/người, ID ổn định; chọn xe trước theo Path openpilot (hành lang ±0,95 m, trễ chuyển, xe chỉ YOLO cần 2 lần); chen ngang (≤20 m, bỏ qua khi rẽ/dưới 7 km/h); cắt ngang; trừ cản xe khi tính cự ly; `Fcw` có chế độ legacy (giống V156) và mới (chống báo giả khi tắc đường).
- `Op.kt`: thêm laneStd/edgeStd (độ tin cậy vạch/lề) vào `Out`.
- `AdasService.kt`: VehDet toàn khung cho mọi nguồn cam (bỏ điều kiện `camSrc=="phone" || scene3d`); nhịp VehDet 400/250/200 ms theo tốc độ, 1000 ms khi dừng đèn đỏ (nhường Traffic Light), giãn khi nóng; cặp khung openpilot 200±60 ms (cũ ±120); bỏ kết quả AI quá 700 ms, mất cam >1 s xoá xe trước/cảnh báo; log `PERF2D` 10 s (FPS, ms suy luận, tuổi kết quả, mất track, cảnh báo); 70mai yaw −1°.
- `Overlay.kt`: khung theo vai trò (xe trước/CHEN/cắt ngang), vạch đỏ cắt quanh khung xe, vạch/lề/đường chỉ vẽ tới đoạn đủ tin cậy (ẩn ở giao lộ).
- `Bench.kt` (mới) + `MainActivity.kt`: Kỹ thuật › "Báo cáo nhận diện 2D", "Đo hiệu năng AI (CPU/GPU/NPU)".
- `tools/core2d/`: benchmark 5 video Record 02–03/12 (V156 → CORE 2D: nhảy xe trước 65→27, vàng giả <25 km/h 51→10, rung cự ly đứng yên 0,35→0,17 m).
- Chưa kiểm nghiệm thực địa. Bàn giao chi tiết: `docs/CORE2D_BAN_GIAO.md`.
- 04/12 (sửa theo 4 video Record 04/12, chỉ `Fusion.kt`): xe cắt ngang/ngược chiều < 1,5 s không làm xe trước, chặn vận tốc tiếp cận ảo (hết PHANH giả giao lộ 06:44:48); xe trước chỉ YOLO tối đa vàng; cùng vết vừa đo bằng openpilot cần ~1,2 s mới chuyển sang cự ly YOLO + hiệu chỉnh tỉ lệ theo vết; dừng: chống rung/nhảy, sửa lỗi giữ mãi cự ly; openpilot chớp mất xe xa giữ 1 s. 9 video: nhảy xe trước 218→88, rung đứng yên 06:55 1,8→0,1 m. Chi tiết `docs/lane/handoffs/issue-22.md`.
- 04/12: nhắc khoảng cách theo luật tách khỏi FCW — vàng do thiếu khoảng cách tối thiểu (TT38 / 1 giây) chỉ hiện khi kéo dài 3 s, không kêu; đỏ/PHANH không đổi. 9 video: vàng 134→13.

## 11/12 — Claude: đo độ trễ cam bằng màn nháy (Issue #38)
- Mới `DoTre.kt`: Cài đặt › Camera › “Đo độ trễ camera” (chỉ cam Wi-Fi). Màn ĐT nháy đen/trắng, úp trước ống kính; trễ = lúc đổi màu → khung cam đầu tiên vượt nửa đường độ sáng (vùng giữa, lấy mẫu thưa). Chưa tính thời gian vẽ màn (~1 khung).
- 70mai: đo lần lượt 4 cấu hình qua `MirrorCam.testVariant70` (0 hiện tại UDP · 1 UDP không đệm max_delay 0/reorder 0/buffer 128 KiB/probesize 32 KiB · 2 TCP · 3 luồng /11), 8 lần mỗi cấu hình, xong trả về 0. Mặc định 0 = không đổi hành vi. Log `DOTRE cam=… cfg=… med=…ms`.
- `AdasService.onFrame`: 1 dòng gọi `frameTap` (null khi không đo).
- Chưa biên dịch bằng CI (chỉ kiểm `DoTre.kt` bằng kotlinc + android-all 7.0). Chưa test xe.
- 12/12 (cùng #38): **Vẽ hình camera bằng GPU** — mới `CamGL.kt` (GLSurfaceView dưới Overlay, shader YUV→RGB + cân màu + làm nét như drawPreview cũ). `AdasService.onFrame` đưa khung qua `glSink` (chép Y/U/V, 30 khung/s; nóng ≥2 thì 15) và bỏ `drawPreview` cho màn ĐT (màn xe vẫn Bitmap). `Overlay`: `glFrame`, `imgDst()`. Cài đặt › Camera › “Vẽ hình camera bằng GPU” (mặc định bật, tắt = cách cũ, mở lại app).
- 12/12: **Đèn quét nhanh khi dừng** — `TLight.offer(still=…)`: giữa 2 lần quét đầy đủ, nếu vừa thấy đèn chính thì mỗi 120 ms chỉ đo lại màu trong đúng hộp đèn đó (`quickCheck`, không chạy YOLO), kết quả chẩn đoán “nhanh”. Chỉ khi xe < 3 km/h và nhiệt < 2; hộp cũ quá 2,5 s thì thôi.
- 12/12: **Đếm giây bù trễ cam** — `TLight.Track.latMs` (AdasService đặt theo số đo DoTre lưu ở SharedPreferences `camlat`, chưa đo thì 70mai 1500 / cam gương 500 / ĐT 150 ms); `cur()` trừ trễ và tự đếm tiếp tối đa 3 s khi cùng cột đèn vẫn đang thấy (trước 1,2 s). Kết quả quét nhanh (`Res.quick`) không đụng bộ xác nhận số.
- 12/12: **Đèn không có bảng đếm** — mới `TlCycle.kt`: học thời gian pha đỏ theo ô lưới ~30 m + hướng 45° (chỉ khi thấy trọn từ lúc bắt đầu đỏ tới xanh, 8–240 s), lần sau hiện “~N” (`Snap.tlEst`, HudBar/Bubble/Overlay), không gửi HUD, không kêu. Log `DENCHUKY`.
- 12/12: **Bắt đèn sớm theo bản đồ** — `RoadInfo` lấy thêm nút `highway=traffic_signals` trong cùng truy vấn Overpass; `signalAhead()` ≤250 m phía trước → quét đèn cả khi > 70 km/h (tới 90) và nhịp 300 ms.
- 12/12: **Báo trước đổi đèn** — `TLight.Track.soon()`: số đếm (đã bù trễ cam) về 0 mà cam chưa thấy đổi màu → `Snap.tlSoon` = 'G' “SẮP XANH” (đang đỏ) / 'R' “SẮP ĐỎ” (đang xanh/vàng), chỉ trong 2,5 s quanh mốc khi cùng cột đèn vẫn thấy; `TlCycle.estimate` tới mốc (≤0) cũng báo SẮP XANH. Hiện ở HudBar/Bubble/Overlay, không đổi gói HUD.

## 24/12 — Claude: gửi hình LANE sang Android box (EVLauncher)
- Mới `box/BoxLink.kt` (cổng TCP + UDP 47620, mã ghép 6 số, HMAC hai chiều) và `box/BoxFeed.kt` (Snap + ảnh xem → câu cảnh báo, khoảng cách, đèn giao thông, hình đã vẽ làn và hộp xe bằng `Overlay` sẵn có). Mặc định **tắt**: Cài đặt › HUD & kết nối › Box trên xe.
- `AdasService`: `prevFan`, `showing`, `onFrame`, `onResult`, `publishScene`, `onCreate`, `onDestroy` mỗi chỗ thêm một nhánh cho box. Box chỉ xin ảnh khi ô LANE đang mở; không xin thì không dựng ảnh.
- `Overlay.forBox`: bỏ báo vượt tốc độ và camera phạt nguội trên hình gửi box (bong bóng trên box đã có). Màn điện thoại, Android Auto và gói HUD không đổi.
- Giao thức giống LANE 2.0.2 (repo EVCarHUD_Android), EVLauncher 0.5.0 trở lên nối được.
- Đã chạy tại máy: kiểm kiểu toàn bộ mã (trừ `LaneCarService.kt`), kiểm thử phần box, và nối thật với mã EVLauncher 0.6.0 trên Robolectric. Chưa thử trên điện thoại, box, xe.

## 24/12 — Claude: LANE gọn (nhánh `lane/claude-ai-gon`, cần #47)
Anh Kevin 24/12: "App LANE mobile còn nhiều cái dư quá, loại bỏ như PiP... chỉ để lại 3 cái chính: kết nối phone / cam hành trình, dùng comma.ai vẽ làn, dùng YOLOX nhận diện vật cản / đèn giao thông". Phần gửi hình sang box vẫn giữ (anh xác nhận).
- **Giữ nguyên thuật toán**: camera (`CamSource`, `MirrorCam`, `Mai70Cam`, `CamGL`, `CameraWifi`, `DoTre`), openpilot (`OpModel`, `Op`, `Fusion`), `VehDet`, `TLight`, `TlCycle`, `Seg7T`, `Beeper`, `box/*`, `CloudLog`.
- **Bỏ**: PiP bản đồ và ô nhiệt, chia đôi màn, bản đồ 3D, cảnh 3D, dẫn đường và nhận link chia sẻ, Waze Mod, VietMap Live, đọc thông báo Google Maps, Android Auto, BLE tới HUD P4, đọc biển báo và mọi cảnh báo tốc độ, camera phạt nguội, truy vấn OSM, Bench, Video Replay, ghi khung chẩn đoán. Bỏ theo quyền Bluetooth, thư viện `androidx.car.app`, khoảng 13 MB tài nguyên.
- **Mới** `MainBar.kt` thay `HudBar`: khoảng cách xe trước, đèn + số giây, nút Cài đặt, hàng trạng thái Camera / Làn / Vật cản / Box (chạm để mở đúng trang). Không hiện tốc độ. Cài đặt còn 6 trang.
- `Overlay.kt` chỉ còn lớp vẽ làn, hộp xe, hộp đèn (khi dưới 15 km/h), cảnh báo và chỉnh điểm tụ. `VehObj.kt` tách từ `SignDet`.
- **Đổi hành vi**: không còn bản đồ OSM báo trước đèn, nên đèn chỉ quét khi xe dưới 70 km/h, nhịp theo tốc độ xe.
- Cùng applicationId nên cài đè lên bản đầy đủ. Bản đầy đủ vẫn ở nhánh `lane/claude-ai-box-228` (0.1.237).
- Chưa thử trên điện thoại, box, xe.
