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

## CORE 2D (Claude, nhánh claude/project-thread-qdzuac, PR #20) — gộp trên V157
Tách riêng với phần V157: APK `lan-core2d-0.1.N-ngày.apk`, bản phát hành `app-lan-core2d-thu` (không đè `app-lan-core-thu`).
Không đổi Camera Engine (MirrorCam/CamSource), TLight, giao thức HUD, giao diện Digital Minimal. 3D vẫn ẩn.
- File mới: `Fusion.kt` (ByteTrack-lite, chọn xe trước theo Path openpilot, chen ngang, cắt ngang, FCW chống báo giả khi tắc đường), `Bench.kt` (đo CPU/XNNPACK/NNAPI), `tools/core2d/` (benchmark 5 video Record 02–03/12).
- `Op.kt`: thêm độ tin cậy vạch/lề (laneStd, edgeStd).
- `AdasService.kt`: VehDet chạy toàn khung cho mọi cam (không còn phụ thuộc 3D), nhịp theo tốc độ/đèn đỏ/nhiệt; cặp khung 200±60 ms; bỏ kết quả AI quá 700 ms, mất cam >1 s xoá xe trước/cảnh báo; log PERF2D mỗi 10 s; 70mai yaw −1°.
- `Overlay.kt`: khung xe theo vai trò (xe trước/CHEN/cắt ngang), vạch đỏ không xuyên xe, chỉ vẽ vạch/lề/đường đủ tin cậy.
- `MainActivity.kt`: Kỹ thuật › Báo cáo nhận diện 2D, Đo hiệu năng AI.
- Đo 5 video (V156 → CORE 2D): nhảy xe trước 65→27, cảnh báo vàng giả <25 km/h 51→10, rung khoảng cách đứng yên 0,35→0,17 m.
