# Báo cáo GitHub của LANE V2 · Issue #8

Chỉ áp dụng cho LANE trên lane/auto-development. Tiến trình đã chạy từ trước checkpoint vẫn dùng mã cũ.

## Cấu hình và cách đọc

Trong tools/autorunner/config.json, khóa tùy chọn bridge.heartbeat_seconds nhận số nguyên, mặc định 180 giây, giới hạn 60–180. Lệnh /live của chủ repo giữ chu kỳ 60 giây trong một giờ. LIVE.md cục bộ vẫn ghi mỗi 10 giây. Dùng đồng hồ đơn điệu để tính khoảng chờ trong phiên.

Runner ưu tiên Issue hiện tại. Khi đổi pha hoặc bắt đầu/kết thúc build, test, Runner đặt cờ gửi ngay ở lượt xử lý kế tiếp. Các sự kiện sát nhau được gộp theo trạng thái mới nhất. Trong lúc CLI làm việc, vòng chờ tiếp tục xử lý mỗi 0,2 giây. Khi đọc nhiều trang, chỉ PATCH bình luận đã nhận diện bằng tài khoản chủ repo và dấu evcarhud-autorunner-v2. Chờ đọc xong mới tạo bình luận nếu thiếu hoặc đổi nhãn. Sau lỗi ghi, đọc lại để tìm bình luận trước khi thử lại.

Nhịp tim chỉ xác nhận bộ điều phối còn hoạt động. Mốc công việc lấy từ pha nhiệm vụ, sự kiện công cụ build/test và checkpoint. Phân loại lệnh dựa trên từ khóa nên cần đối chiếu kết quả kiểm thử. Không suy ra tiến độ từ số dòng CLI. APK và checkpoint gần nhất có thể thuộc Issue trước.

Lỗi mạng chờ 15, 30, 60, 120, 240 rồi tối đa 300 giây. GitHub 403/429 có thể yêu cầu chờ lâu hơn qua Retry-After hoặc X-RateLimit-Reset khi hết hạn mức. Thời điểm thử lại được lưu trong state. Mục tiêu 600 giây áp dụng khi GitHub cho phép ghi, Issue còn hiển thị và đã xác minh quyền. Không gửi bù hàng loạt.

## Kích hoạt sau checkpoint

1. Chủ máy chờ Runner lưu checkpoint, hoàn tất công việc và xác nhận không còn CLI/build đang chạy. Nếu tài nguyên bận, báo BLOCKED. Không chạy thêm phiên song song.
2. Tại thư mục gốc LANE, chạy .\AUTO_RUNNER_LANE.ps1 -Action Drain. Chờ tác vụ LANE Auto Runner V2 rời trạng thái Running và khóa được nhả tự nhiên. Không kill tiến trình, xóa khóa, sửa control.json, đổi gate hoặc chạy Activate/migrate.
3. Chạy python -B -m unittest discover -s tools/autorunner/v2 -p test_reporting.py và .\AUTO_RUNNER_LANE.ps1 -Action Check. Nếu lỗi thì giữ Drain để kiểm tra.
4. Khi đã sẵn sàng chạy tiếp, chủ máy chạy .\AUTO_RUNNER_LANE.ps1 -Action Resume đúng một lần. Xác nhận LIVE.md mới có dòng “Mốc công việc gần nhất”.
5. Trong nhiệm vụ được chủ repo duyệt kế tiếp kéo dài trên 10 phút, đối chiếu ID bình luận và updated_at qua nhiều lần đọc. ID phải giữ nguyên, khoảng cách tối đa 600 giây khi API khả dụng. Kiểm tra mốc công việc đứng yên khi CLI im lặng và thay đổi khi có sự kiện thật. Chỉ ghi nhận triển khai sau khi quan sát thực tế.
