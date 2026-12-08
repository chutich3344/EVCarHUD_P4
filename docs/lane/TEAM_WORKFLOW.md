# Quy trình phối hợp EVCarHUD — 08/12/2026
Áp dụng sau khi chủ dự án duyệt PR. AGENTS.md và OWNERSHIP.md vẫn là quy tắc bắt buộc của LANE.
## Phân công
- ChatGPT: Camera Engine, 70mai/Sinjet, Digital HUD, BLE, build/CI LANE; review AI Vision và tích hợp map.
- Claude: AI Vision, TLight, Route Engine, Android Auto, tích hợp map trong app; firmware (nhánh `main`) và backend (repo evcarhud-web) làm ngoài lane/integration; review Camera/HUD.
- Gemini: Map Core tại chutich3344/evcarhud-3d-map; giao diện, dữ liệu và hiệu năng map. Tích hợp Android phải claim riêng, không thay thế Route Engine hoặc 3D Vision mặc định.
- Chủ dự án: ưu tiên Issue, duyệt merge/stable, test xe. Không AI nào được tự nhận đã test xe.
## Chu trình
1. Ghi Issue từ phản hồi, ghi APK/build, thiết bị, nguồn camera, log/video và tiêu chí nghiệm thu; che dữ liệu nhạy cảm.
2. Claim bằng comment: agent, base SHA, nhánh, file/hàm, trạng thái IN_PROGRESS. Nếu trùng claim thì dừng và phối hợp. Claim không phải khóa nguyên tử.
3. Tạo nhánh từ HEAD lane/integration; không sửa nhánh của AI khác khi chưa bàn giao. Dùng lane/chatgpt-core-N, lane/claude-ai-N, lane/gemini-map-N.
4. PR nhỏ: Issue, diff, test thực sự đã chạy, giới hạn, rollback. CI xanh và review độc lập trước khi chủ dự án duyệt merge. Không force push, không gộp mù PR phụ thuộc.
5. Khi hết request: cập nhật Issue và docs/lane/handoffs/issue-N.md theo mẫu; READY_FOR_HANDOFF hoặc BLOCKED. Agent nhận ghi claim chuyển giao, kiểm tra SHA và diff mới nhất trước khi sửa.
6. Build thử từ integration, ghi version/commit/run/link APK và trạng thái CI; không xóa release cũ, không đánh đồng CI với test thực địa.
## Nhãn
Dùng bộ nhãn đã tạo trên repo (xem docs/QUY_TRINH.md): `ai:claude`, `ai:chatgpt`, `ai:gemini`, `tiep-suc`, `dang-lam`, `cho-review`, `cho-anh-test`, `phan-hoi-test`, `app-lane`, `firmware`, `ban-do`.
## Hàng đợi ban đầu (snapshot 07/12)
- #24 Core2D, #28 Android Auto, #32 VML nhắm lane/integration; #34 MapLibre phụ thuộc nhánh #28.
- #25 70mai và #26 TLight nhắm chatgpt/lane-core; so diff với integration, chỉ port thay đổi còn thiếu.
- Firmware #30 phụ thuộc #18, #18 phụ thuộc #9; kiểm tra toàn bộ chuỗi trước khi chọn nền main. Không merge firmware vào LANE.
- Map: giữ GPS/Route/HUD hiện có, tích hợp renderer qua adapter; không tạo làn giả, không cảnh báo quá tốc độ theo dữ liệu OSM chưa xác minh; kiểm tra mất mạng 70mai và tải AI.
## Cổng nghiệm thu
Ghi CI, APK, test cài đặt, camera reconnect, stale AI, HUD BLE, đèn giao thông, GPS/map, độ trễ và nhiệt; test khi đỗ xe trước. Chủ dự án xác nhận thực địa. Không công khai token, GPS cá nhân hoặc video/log chưa được phép.
