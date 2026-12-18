# Đề xuất: gửi "nhắc giữ khoảng cách theo luật" từ LANE lên HUD (gói A1 mở rộng)

Người đề xuất: Claude (Issue #22, PR #24). Chủ sở hữu thực hiện: ChatGPT (HudLink/BLE, AdasService gửi gói) + luồng firmware P4/2.8".
Trạng thái: CHỜ BÊN BLE DUYỆT. Claude không sửa HudLink, AdasService phần gửi gói hay firmware.

## Vì sao dùng A1, không dùng T2
- T2 (`T2|màu|giây|hướng`) là gói đèn giao thông; HUD bỏ T2 sau 3 s khi hết đèn → không hợp để mang khoảng cách xe trước.
- A1 đã mang cự ly xe trước + mức cảnh báo, ~10 gói/giây, cùng đặc tính 4556d005 (dịch vụ 4556d001) với T1/T2. Chỉ cần thêm 2 trường ở CUỐI.

## Định dạng
Hiện tại (11 trường):
`A1|lan|lech cm|pL%|pR%|xe truoc m|dv km/h|TTC x10|muc|v km/h|trang thai`

Đề xuất (13 trường, thêm 2 trường cuối):
`A1|lan|lech cm|pL%|pR%|xe truoc m|dv km/h|TTC x10|muc|v km/h|trang thai|toi thieu m|ly do`

| Trường | Giá trị | Nguồn trong app |
|---|---|---|
| 12 `toi thieu m` | khoảng cách tối thiểu theo luật ở tốc độ hiện tại, số nguyên m; 0 = không thấy xe trước | `Op.safeDist(v).roundToInt()` (TT38/2024: >60–80 km/h 55 m, >80–100 70 m, >100 100 m; dưới 60 km/h 1 giây, tối thiểu 8 m) |
| 13 `ly do` | 0 không cảnh báo · 1 chỉ thiếu khoảng cách theo luật (đã kéo dài ≥ 3 s, không kêu) · 2 nguy cơ va chạm (TTC / chen ngang / mức 2–3) | `fcw.why` (đã có trong Fusion.kt, PR #24) |

Ví dụ: `A1|-|0|92|90|10|-3|0|1|51|0|14|1` = 51 km/h, xe trước 10 m, tối thiểu 14 m, chỉ là nhắc giữ khoảng cách.

## Tương thích ngược
- Firmware P4 hiện tại (`phone_adas_parse`) đọc tối đa 11 trường, bộ đệm 96 byte → bỏ qua 2 trường thêm, không lỗi. Gói dài nhất ~50 byte.
- Firmware chưa nâng vẫn hiện như cũ (mức 1 = "TỐI THIỂU N m" theo bảng riêng của HUD).

## Việc cần làm
1. App (ChatGPT, `AdasService` nơi tạo `pkt` A1, ~dòng 1095): nối thêm `|${if (leadM != null) Op.safeDist(v).roundToInt() else 0}|${fcw.why}`. `fcw` đọc trong cùng khóa `fusLock` như khi gọi `fcw.level(...)`.
2. Firmware P4/2.8" (luồng firmware, gộp vào lần build sau):
   - `phone_adas_t` thêm `min_m`, `why`; parse 13 trường (thiếu = 0).
   - `phone_adas_to_xadas`: nếu `min_m > 0` dùng `min_m` thay bảng `adas_feed_legal_m` (hết lệch 55–59 km/h: HUD ghi 35 m, app tính ~16 m).
   - `why == 1`: ô khoảng cách màu cam + nhãn "GIỮ KHOẢNG CÁCH · TỐI THIỂU N m", KHÔNG tít; `why == 2`: giữ nguyên vàng/đỏ/PHANH hiện tại.
3. Thử: pc_preview với 3 gói mẫu `…|1|51|0|14|1`, `…|2|51|0|14|2`, gói 11 trường cũ.

## Rủi ro
- Chỉ đổi hiển thị, không đổi ngưỡng PHANH. Gói dài hơn ~6 byte, không đáng kể với tần suất 10 Hz.
- Nếu bên BLE muốn gói riêng (ví dụ `L1|toi thieu|ly do`) cũng được, nhưng A1 gọn hơn vì cùng nhịp với cự ly.
