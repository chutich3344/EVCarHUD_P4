# Bàn giao CORE 2D (Claude) — 03/12/2026

**Nền:** `chatgpt/lane-core` @ c2aef74 (V160). **Nhánh:** `claude/lane-core2d-v160`. Cherry-pick sạch 2 commit CORE 2D, không xung đột với V157–V160 (V160 sửa TLight/HudLink/pushTl; CORE 2D sửa VehDet/lead/FCW/overlay vạch).

## Phạm vi file
| File | Loại | Ghi chú |
|---|---|---|
| `adas/Fusion.kt` | mới, thuần Kotlin | Tracker + chọn lead + cut-in/cross + Fcw. Không phụ thuộc Android → chạy được bằng `tools/core2d/Harness.kt` |
| `adas/Bench.kt` | mới | Đo ONNX Runtime CPU 1/2/4, XNNPACK, NNAPI fp16/fp32 |
| `adas/Op.kt` | sửa nhỏ | `Out.laneStd`, `Out.edgeStd` |
| `adas/AdasService.kt` | sửa | Gọi VehDet (`vehPeriod`), `fus.onDets/onOp/decide`, `fcw.level`, `STALE_MS`, `PAIR_TOL`, `perfLine()`, `CAL70_YAW` |
| `adas/Overlay.kt` | sửa | `drawScene` (cắt vạch quanh xe, giới hạn tầm vẽ), `drawTracks` mới |
| `adas/MainActivity.kt` | sửa | 2 mục trong menu Kỹ thuật |
| `adas/VehDet.kt` | chú thích | Không đổi logic |

Không đụng: MirrorCam/CamSource, HudLink/BLE, TLight, giao diện Digital HUD, workflow.

## Điểm nối khi tích hợp
- Luồng VehDet gọi `fus.onDets(...)` trong `synchronized(fus)`; vòng openpilot gọi `fus.onOp(o, t)` rồi `fus.decide(...)` → `Snap.fz`.
- Muốn quay về hành vi V156 của FCW: `Fcw(legacy = true)`.
- `Fusion.applyPitch=false`: tự chỉnh pitch mới ước lượng, chưa áp dụng.

## Kiểm thử
- Biên dịch cục bộ toàn bộ `adas/*.kt` (kotlinc 2.0.21 + android-all-14 + onnxruntime 1.20): OK.
- Benchmark: `tools/core2d/extract.py` (openpilot 5 Hz + YOLOX 4 Hz) → `Harness.kt` (chạy đúng Fusion.kt) → `render.py`. 5 video 70mai Record 02–03/12.
- Bản thử nội bộ trước khi đổi nền: lan-core2d-0.1.159 (V157 + CORE 2D). Bản trên V160 chưa build.

## Còn mở
- Đo CPU/GPU/NPU trên máy thật (menu Đo hiệu năng AI), độ trễ cam thật.
- Ngưỡng chen ngang/cắt ngang mới chỉnh trên 15 phút video; Sinjet/cam điện thoại chưa có clip.
- Rung cự ly đứng yên clip 06:54 còn 0,77 m.
