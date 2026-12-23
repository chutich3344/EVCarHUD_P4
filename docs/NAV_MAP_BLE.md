# Giao thức BLE: app EVCarHUD Nav → HUD P4 (màn bản đồ + làn)

App mobile mới dùng **chung kết nối BLE** với dịch vụ EVCarHUD `4556d001-8c2a-4b7e-9d3f-5a1c0e7b2f10` (đã có từ fw 1.0.x).
GOFA vẫn nối thẳng HUD (UUID riêng); Waze Mod do app đọc qua Data API rồi chuyển tiếp. HUD tự gộp.

| Đặc tính | Kiểu | Nội dung |
|---|---|---|
| `4556d005` | ghi, chữ UTF-8 | `D1` dẫn đường (có sẵn), **mới**: `E1`, `N1`, `L2` |
| `4556d007` | ghi, nhị phân LE | **mới**: bản đồ `O` `W` `R` `P` `C` |

MTU HUD xin 247 → mỗi lần ghi tối đa **244 byte**. App phải chia gói.

## 4556d007 — nhị phân (little-endian)

Toạ độ là **mét** theo hệ ENU quanh gốc `O` (x = đông, y = bắc), kiểu `i16` (±32 km).

| Byte đầu | Trường | Ý nghĩa |
|---|---|---|
| `'O'` | `i32 lat×1e7, i32 lon×1e7` | Gốc mới. HUD xoá hết đường + tuyến. Gửi khi bắt đầu hoặc xe ra xa gốc > 20 km |
| `'W'` | `u8 seq`, rồi lặp `[u8 cls, u8 n, n × (i16 x, i16 y)]` | Đoạn đường phố quanh xe. cls 0 = nhỏ (xám), 1 = lớn (cam), 2 = cao tốc/quốc lộ (cam đậm). HUD giữ tối đa 2.200 đoạn / 14.000 điểm |
| `'R'` | `u16 idx, u16 total`, rồi `k × (i16 x, i16 y)` | Tuyến xanh, chia nhiều gói theo `idx`. HUD chỉ vẽ khi đủ tới điểm `total-1`. Tối đa 4.000 điểm |
| `'S'` | `u8 n, [i16 x_m, i16 y_m, u8 len, tên UTF-8 ≤31 byte]×n` | 23/12: tên phố chính phía trước xe (≤12), thay toàn bộ; HUD vẽ chữ trên nền tối, bỏ chữ trùng / che xe. `'O'` xoá |
| `'P'` | `i32 x_cm, i32 y_cm, u16 hướng (0,01°, 0 = bắc, cùng chiều kim), u16 tốc độ (0,1 km/h), u16 route_idx (0xFFFF = không), u8 giới hạn km/h, u8 cờ (bit0 đang dẫn, bit1 hiện bản đồ cả khi không dẫn, bit2 HUD dọc 320x480: màn bản đồ/làn quay dọc, các màn khác giữ ngang, bit3 biển là số ước tính theo luật — viền xám, bit4-5 chế độ HUD do app chọn: 0 không đổi, 1 tự động, 2 ngày, 3 đêm — HUD chỉ áp khi giá trị đổi và lưu NVS). bit0 = 0 thì HUD không vẽ tuyến cũ` | Vị trí xe, 2–10 lần/giây. Không có `P` > 4 s → HUD bỏ màn bản đồ |
| `'C'` | `u8 what` | Xoá: bit0 đường phố, bit1 tuyến |

## 4556d005 — chữ (mới)

- `E1|mã HLP|mét|nguồn|giá trị` — cảnh báo đang tới gần (nguồn: `W` Waze, `V` VietMap Live, `C` camera AI). `E1|-` = hết. Giữ 6 s nếu không gửi lại.
  Mã theo HLP (`2` camera tốc độ, `3` camera đèn đỏ, `1` CSGT, `8` đổi tốc độ — giá trị = km/h mới, `6` kẹt xe — giá trị = phút…).
- `N1|A|chữ` đã đến nơi (tít 3, hiện 6 s) · `N1|S|chữ` tới điểm dừng (tít 2) · `N1|R|chữ` đang tìm lại đường (tít 1, viền vàng).
- `L2|số làn|làn xe|tin cậy %|xe trước m|T/P|km/h|giới hạn|tối thiểu|cấm vượt 0/1|tên đường` — làn từ camera hành trình khi **không** dẫn đường, 5–10 lần/giây. `T` = 2D nhìn từ trên, `P` = 3D phối cảnh. Không có `L2` > 3 s → HUD về màn thường.

`D1|…` giữ nguyên như cũ; HUD dùng nó cho thẻ rẽ + giờ đến trên màn bản đồ.

## Khi nào HUD hiện màn nào

1. Có `P` < 4 s **và** (có tuyến hoặc D1 đang dẫn) → màn **bản đồ** (vạch xanh, thẻ rẽ, vòng tốc độ + biển lồng, thẻ cảnh báo).
2. Ngược lại có `L2` < 3 s → màn **làn** 2D/3D.
3. Còn lại → màn HUD cũ (Waze/GOFA/đồng hồ) như fw 1.0.63.

Vòng tốc độ: xanh = bình thường · vàng = có cảnh báo vàng · **đỏ chớp** = vượt giới hạn > 2 km/h.

Code: `main/navmap.c`, giả lập PC: `NAVMAP=1 bash tools/pc_preview/build.sh` (`NMDAY=1` ban ngày, `NMVID=1` xuất từng khung).
