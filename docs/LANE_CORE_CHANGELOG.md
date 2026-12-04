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
