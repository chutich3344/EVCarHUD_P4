# EVCarHUD cho Waveshare ESP32-S3-LCD-3.16

Firmware HUD màn thanh ngang 820×320, ghép từ hai dự án có sẵn:

- **Từ bản S3 2.8" (2.9):** Bluetooth LE cho Waze Mod, GOFA, app làn đường và xADAS; cập nhật OTA qua app; chế độ trình diễn; nút BOOT.
- **Từ bản P4 (1.0.63):** bộ giải mã HLP/1, bộ biển báo và mũi tên, phông chữ Inter, đèn giao thông, làn đường, cảnh báo VietMap Live, âm lịch, đồng hồ RTC.
- **Viết mới:** giao diện 820×320 (`dashboard.c`), điều khiển màn ST7701 (`board.c`), RTC PCF85063.

![Giao diện](docs/giao-dien.png)

## Nạp firmware

Cắm USB-C, nạp file gộp ở địa chỉ `0x0`:

```
esptool.py --chip esp32s3 write_flash 0x0 evcarhud-316-0.1.0.bin
```

Nếu máy tính không thấy cổng COM: giữ BOOT, bấm RESET, thả BOOT rồi nạp lại. File gộp nạp ở `0x0` xoá cài đặt đã lưu.

## Lần chạy đầu

1. Màn thử màu hiện 1,5 giây: đỏ (trên trái), xanh lá (trên phải), trắng (dưới trái), xanh dương (dưới phải). Đúng rồi thì tắt trong `menuconfig > EVCarHUD`.
2. Logo 3 giây, sau đó là màn đồng hồ chờ kết nối.
3. Tên Bluetooth: `EVHUD-316`. Muốn xem không cần điện thoại thì giữ BOOT 5 giây để bật trình diễn.
4. Hình trôi hoặc nhiễu ngang khi Bluetooth chạy: giảm `Xung diem anh cua man hinh` từ 18 xuống 16 MHz.

## Nút BOOT

| Thao tác | Màn chính | Trong Cài đặt |
|---|---|---|
| Bấm 1 lần | Đổi Tự động / Ngày / Đêm | Sang mục kế |
| Bấm 2 lần | Xoay hình 180° | Chọn |
| Giữ 1 đến 5 giây rồi thả | Mở Cài đặt | |
| Giữ 5 giây | Bật / tắt trình diễn (tự khởi động lại) | |

## Khác hai bản cũ

- Board không có cảm ứng, loa, đèn LED và cảm biến sáng, nên không có tiếng cảnh báo. Quá tốc độ báo bằng ô đỏ, xe trước quá gần báo bằng viền đỏ.
- **GOFA:** MAC Bluetooth của board (xem trong Cài đặt) phải được đăng ký với GOFA. Mã model gửi đi là `EVH316` / `S3-REV1`.
- **OTA qua app:** mã model là `lcd316`. Máy chủ evcarhud.com phải có model này thì app mới thấy bản mới.

## Chân

| Chức năng | GPIO |
|---|---|
| RGB DE / PCLK / VSYNC / HSYNC | 40 / 41 / 39 / 38 |
| B0–B4 | 21, 5, 45, 48, 47 |
| G0–G5 | 14, 13, 12, 11, 10, 9 |
| R0–R4 | 17, 46, 3, 8, 18 |
| ST7701 CS / SCK / SDA / RESET | 0 / 2 / 1 / 16 |
| Đèn nền (đảo, mức thấp = sáng) | 6 |
| I2C SDA / SCL (RTC 0x51) | 15 / 7 |
| Nút BOOT (chung chân với CS) | 0 |

Nguồn: [mã mẫu của Waveshare](https://github.com/waveshareteam/ESP32-S3-LCD-3.16).

## Build

ESP-IDF 5.5:

```
idf.py set-target esp32s3
idf.py build
idf.py merge-bin -o evcarhud-316.bin
```

Xem giao diện trên máy tính, không cần board: `bash tools/pc_preview/build.sh`, ảnh ra ở `tools/pc_preview/out`.
