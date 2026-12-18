# 70MAI LOW LATENCY ENGINE — báo cáo & bàn giao (04/12/2026)

Agent: Claude · Nhánh: `claude/70mai-low-latency` · Nền: `chatgpt/lane-core` @ f66ac4c (CORE mới nhất lúc bắt đầu)
Trạng thái: đã biên dịch + CI build APK thử riêng. **Chưa test trên xe / chưa đo độ trễ tuyệt đối.**

## 1. Phân tích APK hãng (đã đọc thật, không suy đoán)
Nguồn: Drive `70mai_4.5.0_APKPure.xapk` → `com.banyac.midrive.app.na` + `config.arm64_v8a.apk`, dịch ngược bằng jadx 1.5.1.

| Hạng mục | App 70mai | Nơi đọc |
|---|---|---|
| Engine live | **ijkplayer** (libijkffmpeg/libijkplayer/libijksdl), không VLC cho dòng này | `IjkRtspStreamPlayerFragment`, `utils/f0.T0()` |
| URL | `rtsp://192.168.0.1:554/livestream/12` (mắt trước), `/13` (mắt sau) | `dashcam/constants/c.java` |
| Giao thức | RTSP **UDP**; TCP chỉ bật cho vài máy vivo (`o2()`) | `f0.o2()` |
| Model cam của anh | DR1400_B51 = `Mai14003KDashCamIntl` → `Mai1400DashCam`, `rtspLowDelay()=false` (không `codec_low_delay`) | `Mai1400DashCam.java` |
| Giải mã H.264 | `mediacodec=0` → **giải mã phần mềm ijkffmpeg (đa luồng)**, MediaCodec chỉ cho HEVC | `IjkVideoView.createPlayer()` |
| Bộ đệm | `probesize=200`, `analyzeduration=1`, `analyzemaxduration=100`, `flush_packets=1`, `packet-buffering=0`, `max-buffer-size=0`, `min-frames=2`, `max_cached_duration=3`, `infbuf=1`, `framedrop=5`, `start-on-prepared=1`, `fast=1` | như trên |
| Hiển thị | ijk vẽ thẳng lên Surface (không chép YUV, không đổi màu trên Java) | |
| Giữ phiên | heartbeat riêng; LANE dùng register 3 s (đã xác nhận 0.1.109) | |

**Kết luận:** app hãng ít trễ vì (1) không có bộ đệm phát (packet-buffering 0, infbuf, framedrop) và (2) giải mã đủ nhanh để luôn bắt kịp luồng, vẽ thẳng ra màn. LANE cũ dùng `FFmpegFrameGrabber.grabImage()` giải mã phần mềm + sws scale + chép YUV trên **một luồng**; log cũ ~12 khung/s → nếu cam đẩy nhanh hơn, gói UDP dồn trong buffer socket → trễ tích luỹ ~1–2 s. (Tốc độ đẩy thật của cam cần log mới `MAI70 mc in=…/s` xác nhận.)

## 2. Thay đổi
| File | Thay đổi |
|---|---|
| `adas/Mai70Cam.kt` (mới) | Engine 70mai riêng: FFmpeg **chỉ demux** (`grabPacket`, không giải mã) → **MediaCodec phần cứng** (`low-latency`, `priority=0`, `vendor.qti-ext-dec-low-latency.enable` nếu máy hỗ trợ; lỗi thì cấu hình lại không tuỳ chọn) → `ImageReader` YUV_420_888 + `acquireLatestImage` (luôn khung mới nhất) → `onFrame(YuvFrame)` như camera điện thoại. Mốc thời gian khung = lúc gói tới (elapsedRealtime). |
| | Dự phòng: MediaCodec lỗi cấu hình / không có bộ giải mã / 2 lần 4 s không ra khung → chạy `MirrorCam("70mai")` (FFmpeg cũ, không sửa), nhớ theo `Build.FINGERPRINT`. Cài đặt › "Bộ giải mã 70mai" để thử lại MediaCodec. |
| | 1 phiên duy nhất: 1 `NetworkCallback`/phiên, gắn số thế hệ (gen) — callback phiên cũ bị bỏ qua; mở phiên mới tự đóng phiên 70mai cũ còn chạy; đóng = huỷ callback + nhả bind ngay. Engine dự phòng chỉ xin mạng sau khi engine chính đã nhả. |
| | Tự phục hồi không restart khi đang tốt: chỉ mở lại khi không có gói > 4 s, có gói nhưng không ra khung > 3 s, mất mạng, hoặc đổi kích thước luồng. Không còn mở lại định kỳ/đổi profile luân phiên. Register chỉ 1 lần/mạng (không "ting" khi nối lại), heartbeat register 3 s. |
| | Log `MAI70`: thời gian lấy mạng / đăng ký / mở luồng, gói đầu, khung đầu (ms từ lúc bắt đầu), tên decoder + low-latency, mỗi 5 s: gói vào/s, decode fps, deliver fps, decAvg/decMax (ms giải mã), onFrameAvg (ms render/xử lý), dropIn, ptsDrift, số lần nối lại. Không ghi SSID/mật khẩu. |
| `adas/CameraWifi.kt` | `markOk/everOk`: cam đã từng lên hình (Wi-Fi ẩn hoặc thường) → lần sau không bắt chọn lại. `forget` xoá cờ. Không lưu mật khẩu thêm. |
| `adas/MainActivity.kt` | Hộp "Kiểm tra kết nối"/chọn Wi-Fi chỉ hiện khi cam **chưa từng** lên hình; mục "Bộ giải mã 70mai". |
| `adas/AdasService.kt` | `makeCam`: 70mai → `Mai70Cam`, Sinjet vẫn `MirrorCam`; `rebuildCamGuarded`/`calibInfo` nhận cả 2 lớp. Không đụng AI/TLight/Overlay/Openpilot/T1-T2. |
| `.github/workflows/android-adas.yml` | Nhánh này build APK `lan-mai70-0.1.N`, release riêng `app-lan-mai70-thu` (không đè `app-lan-core-thu`). **Bỏ khi tích hợp.** |

Không sửa: `MirrorCam.kt` (Sinjet + dự phòng 70mai giữ nguyên), TLight, Traffic/Tracking AI, Overlay, Openpilot, HudLink/T1/T2, firmware.

## 3. Thử nghiệm
- Biên dịch cục bộ toàn bộ `adas/*.kt` (kotlinc 2.0.21 + android-all-14 + javacv/ffmpeg 1.5.10): OK.
- CI build APK: xem release `app-lan-mai70-thu`.
- **Chưa** chạy trên máy thật với cam; chưa có số độ trễ. Không giả lập được MediaCodec + cam 70mai trong cloud.

### Cách đo trên xe (5 phút)
1. Cài APK, chọn 70mai, mở màn hình LANE. Log cloud lọc `MAI70`.
2. Kiểm: `MediaCodec c2.qti.avc.decoder lowLatency=true`, `khung đầu …ms`, mỗi 5 s `decode≈in` (≈ fps cam), `decAvg` < 30 ms, `ptsDrift` không tăng dần, `reconnect` đứng yên.
3. Độ trễ tuyệt đối: quay màn LANE cạnh đồng hồ bấm giây đặt trước cam (hoặc mở app 70mai và LANE trên 2 máy) → so khung.
4. Nếu thấy `→ FFmpeg dự phòng` → gửi log để xem lý do.

## 4. Rủi ro
| Rủi ro | Mức | Xử lý |
|---|---|---|
| Decoder không xuất được ra ImageReader YUV trên máy cụ thể | TB | tự chuyển FFmpeg sau 2×4 s, nhớ theo máy |
| Hiển thị trên LANE vẫn là ảnh preview Bitmap ~10 khung/s do `AdasService.drawPreview` (phần CORE) → mắt thấy giật dù engine 30 fps | TB | ngoài phạm vi engine; bước sau: vẽ preview từ Surface/GL hoặc nâng nhịp preview cho 70mai (cần CORE duyệt) |
| Mất gói P-frame khi decoder đầy (drop input) → nhoè đến I-frame kế | Thấp | chờ input tối đa 50 ms; log `dropIn` |
| Kích thước luồng khác lần nhớ → mở lại 1 lần | Thấp | tự nhớ kích thước mới |
| probesize 32 KB (app hãng 200 B) — mở nhanh, đủ đọc SPS từ SDP | Thấp | nếu cam không gửi sprop → decoder đọc SPS trong luồng |
| Khung ra kích thước gốc của luồng (không scale theo 720p/1080p) | Thấp | AI/preview đọc kích thước động; log ghi kích thước |

## 5. Tích hợp về CORE / lane/integration
1. Lấy commit trên nhánh trừ thay đổi workflow (`git checkout claude/70mai-low-latency -- android-adas/app/src/main/java/com/evcarhud/adas/Mai70Cam.kt` + áp diff nhỏ ở AdasService/CameraWifi/MainActivity).
2. AdasService: chỉ 3 điểm (`makeCam`, `rebuildCamGuarded`, `calibInfo`) — kiểm xung đột với thay đổi camera mới của CORE.
3. Giữ `MirrorCam` của CORE làm dự phòng (Mai70Cam gọi constructor `MirrorCam(ctx,onFrame,onErr,onSize,log,"70mai",hd)` — nếu CORE đổi chữ ký thì sửa 1 dòng `startFallback`).
4. Test xe theo mục 3 trước khi merge; chỉ integration phát hành APK unified.
