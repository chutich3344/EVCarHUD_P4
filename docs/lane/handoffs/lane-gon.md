# Bàn giao — LANE gọn
AI đang giữ: Claude · Nhánh: `lane/claude-ai-gon` (từ `lane/claude-ai-box-228`, cần #47) · Cập nhật: 24/12

## 1. Đã làm
- Bỏ mọi phần ngoài camera, comma.ai vẽ làn, YOLOX vật cản + đèn, gửi hình sang box. Danh sách ở `docs/LANE_CORE_CHANGELOG.md` mục 24/12.

## 2. Đang dở
- Chưa thử thật trên điện thoại, box, xe.

## 3. Bước tiếp theo
1. Anh Kevin cài thử, xem màn chính mới, làn, vật cản, đèn, ô LANE trên box.
2. Anh quyết bản gọn thay bản đầy đủ hay để hai bản. Không gộp vào `lane/integration` trước khi anh quyết, vì PR này xoá Android Auto, HUD BLE, bản đồ của các AI khác.

## 4. Cách build / test
- Build: workflow “Build app Lan (openpilot)” chạy tay trên nhánh này. Test: `box/BoxWordsTest`.

## 5. Rủi ro / chú ý
- Quay lui: cài lại bản đầy đủ phải gỡ bản gọn trước (số bản thấp hơn), mất cài đặt đã lưu.
- `tools/sync-map3d.sh`, `tools/sim_bien.py`, `tools/build_icons.py` không còn dùng ở nhánh này, giữ để các nhánh khác khỏi xung đột.
