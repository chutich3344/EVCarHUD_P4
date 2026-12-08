# Changelog
V160 — 03/12/2026: integration baseline, see [handoff](HANDOFF.md) and [historical CORE changelog](../LANE_CORE_CHANGELOG.md).
Next: unified workflow, branch/issue coordination, no Android source changes in setup commit.

05/12/2026 — Issue #27 (Claude): Android Auto hiện layout LANE trên màn xe (car/LaneCarService, CarBus; AdasService showing/prevFan; Car App 1.7.0). Chưa build. [Bàn giao](handoffs/issue-27.md). Bổ sung: khung hẹp VinFast chia trên/dưới; nguồn dẫn đường LANE/Waze/Google Maps (GmapsNotif). Bố cục mới (HudBar) cho cả điện thoại + màn xe, 6/4·4/6·1 màn, YouTube WebView, popup + RemoteActivity.
- 05/12: ẩn thanh HudBar khi mở Cài đặt trên điện thoại (trước đó đè lên màn Cài đặt kính mờ) — Issue #27.
- 05/12: chia đôi trên điện thoại theo giả lập đã chốt: trái 60% camera phủ kín + thanh số liệu đủ 4 ô, phải 40% bản đồ LANE vuông góc, thanh tiêu đề ngang mép thanh trên (TileMap.square/bannerPx) — Issue #27.
- 05/12: gộp nhánh claude/project-thread-78p874 (234041f: TLight mới — ghép đèn xa, chọn màu đa số trên giàn; Mai70Cam; ô MAP không tắt sau 30 s) để bản thử có đèn mới. Xung đột: giữ HudBar/Overlay.bars, TileMap.square (flatSplit để false), giữ cả 2 dòng Cài đặt.
- 06/12: cửa sổ hẹp/gần vuông (rộng < 1,3× cao, vd ô trái Cavio trên màn xe): không chia đôi, không PiP bản đồ, chỉ cam + thanh số liệu — Issue #27.
- 06/12: Cài đặt Camera thêm công tắc thử 'Giải mã nhanh 70mai' (mặc định TẮT) → Mai70Cam (MediaCodec, FFmpeg dự phòng); tắt = MirrorCam như V179. Chạm Camera Engine (ChatGPT) — chủ dự án chọn qua thẻ quyết định.
- 06/12 (Issue #27): Man xe tu so bo cuc voi remote moi Snap (khong chi dua listener Prefs); bien Waze/GOFA HUD chuyen sang ghi Waze khi Waze Mod noi thang hoac remote chon nguon Waze (truoc luon ghi GOFA -> chip GOFA sang nham). AdasService.navName() (claim ham).
- 06/12 (Issue #27, Kevin so ban thiet ke): o ban do chia doi luon co bang tren (chua dan duong: 'Chua dan duong / Mo dan duong tren <nguon>') + thanh duoi (phut·km | gio den; chua co: gio hien tai) ngang mep thanh so lieu cam (TileMap.footPx = HudBar.botH); o den thanh duoi luon hien (xam '--' khi chua thay den).
- 06/12 (Issue #27): Mai70Cam bo goi ton dong luc mo luong (doc <10 ms) roi bat dau tu keyframe ke tiep — video 14:11 do tre ~3 s (MirrorCam, log RT154 giai ma 29-30 khung/s ptsDrift ~0 → tre co dinh tu luc mo, khong phai giai ma cham).
- 06/12: Kevin bat Giai ma nhanh -> den + vang app (khong co dau vet, nghi loi native). Them dau 'trying' (mai70_engine): lan sau mo app tu tat cong tac, ve FFmpeg.
- 06/12: MirrorCam (70mai) bo goi ton dong luc mo (doc <10 ms, toi da 2,5 s) + log so goi bo — kiem tre 3 s co nam o bo dem UDP 1 MB khong. Sua file Camera Engine theo yeu cau chu du an (Kevin), bao ChatGPT o Issue #27.
- 06/12: MirrorCam 70mai log TRE70 (tre that theo RTCP start_time_realtime) moi 5 s cung RT154.
- 06/12: MirrorCam 70mai giai ma thread_type=slice + flags=low_delay (bo tre frame-threading ~0,27 s).
- 06/12: popup 'Da noi Android Auto' chi hien 1 lan (co chung ca app, MainActivity bi tao lai -> 2 popup); WebView YouTube chan link khong phai http(s) (bam 'mo bang ung dung' bi treo); remote them nut Quay lai / Tai lai / Trang chu YouTube.
- 06/12 (Claude, Issue #27): man xe 1 man YouTube -> bong bong ADAS trong suot co dinh goc phai tren (car/Bubble.kt): km/h | bien | xe truoc | re; thay den giu km/h + den/giay; den xanh luc dung 'DI'; canh bao va cham phu do + dung video; cham bong bong -> camera. Cong tac carBubble (mac dinh bat).
- 06/12 (Claude, Issue #27): remote 6/4·4/6 không cho 2 ô cùng nội dung (vd 2 Camera) → nút trùng ở ô kia hiện mờ, không chọn được (còn hộp thoại dự phòng); từ 1 màn sang chia mà trùng thì tự đổi ô phải + báo.
- 06/12 (Claude): remote thêm công tắc Bong bóng ADAS (1 màn YouTube).
- 06/12 (Claude, chủ dự án duyệt): thêm Gemini vào phân quyền — map3d/ (bản đồ 3D, Issue #29), nhánh lane/gemini-map-N.
- 06/12 (Claude): HudBar ô đèn không vượt nút ◫/⚙, chữ DỪNG/CHẬM tự thu nhỏ (ảnh màn xe 20:01 bị cắt 'DỪ').
- 06/12 (Claude, TLight): cùng cột đèn đang theo đổi màu đúng chu kỳ (R→G, G→Y/R, Y→R/G) + tin cậy ≥0,40 (đêm 0,45) → nhận ngay 1 lần quét (trước 2–3); chờ xác nhận thì giữ màu cũ trừ xanh. tlreplay log 06/12 tối: 55→56 lần hiện, không thêm báo sai (log 1 dòng/s nên không đo được phần lợi dưới 1 s).
- 06/12 (Claude): màn xe giữ VirtualDisplay/WebView khi Android Auto huỷ-trả Surface (gạt xi nhan → YouTube không tải lại từ đầu); chạm WebView gắn nguồn cảm ứng; remote thêm ⏪10s/⏯/10s⏩; đổi YouTube sang ô khác thì dừng video + ẩn hẳn.
- 07/12 (Claude, Issue #33, chủ dự án duyệt giả lập): ô bản đồ dùng bản đồ 3D MapLibre (repo evcarhud-3d-map, chế độ nhúng `?embed=1`) — `map3d/Map3DView` (WebView) nằm dưới TileMap, TileMap chỉ vẽ bảng rẽ/thanh dưới khi 3D sẵn sàng; Route.kt + gói D1 giữ nguyên; lỗi tải → tự về 2D, thử lại sau 60 s. Cả điện thoại và màn xe. Cài đặt → Hiển thị → "Bản đồ 3D (MapLibre)" (mặc định bật). Chưa build. [Bàn giao](handoffs/issue-33.md).
Issue #31 — 07/12/2026 (Claude): đọc VietMap Live qua widget (VmlWidget.kt) → biển VML vào luật nguồn biển + S1 lên HUD; gói mới V1 (biển sắp tới + 2 cảnh báo) chờ firmware. [Bàn giao](handoffs/issue-31.md).
