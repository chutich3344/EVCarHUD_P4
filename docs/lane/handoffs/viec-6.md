# Việc #6 — Bỏ PiP, cải thiện kết nối, AAB thử xe (18/12/2026)

Người làm: Claude (phòng Designer). Nhánh `tiem/viec-6-mxsh7iby`, base f747bf8.
Nền: gộp `lane/candidate-v228` 4bc100b (bản CEO đang cài) + Layout Lab `tiem/viec-1-mxs5g600` cc6904f. Gộp sạch, không xung đột.

## Thay đổi
- `MainActivity.kt` (showPips, goNav, Cài đặt > Hiển thị): bỏ hẳn cửa sổ nổi (bản đồ góc + ô nhiệt). Không chia đôi = camera toàn màn. Xem bản đồ bằng nút ◫ (chia 6/4). Bắt đầu dẫn đường thì tự mở chia 6/4 (trừ cửa sổ hẹp). Bỏ 2 công tắc "Ẩn cửa sổ nổi (PiP)" và "Bản đồ góc". Bản đồ ẩn thì không cập nhật/vẽ. Prefs `showMap/hidePip/mapCorner` giữ nguyên để không vỡ dữ liệu cũ.
- `CloudLog.kt` (post, wantCell, close): không xin giữ 4G trước mỗi lần gửi; chỉ xin khi mọi đường hiện có đều lỗi (vd Wi-Fi cam gương không Internet). `close()` gửi gói cuối trên luồng cloudlog (trước chạy luồng chính bị Android chặn mạng) và `unregisterNetworkCallback` để không rò yêu cầu 4G mỗi lần mở lại dịch vụ. Đây là phần 1 của phương án Việc #5.
- `app/build.gradle.kts` (build thuộc ChatGPT theo OWNERSHIP, cần review): `LANE_VERSION_CODE` ghi đè versionCode; `LANE_UPLOAD_STORE_FILE/_STORE_PASSWORD/_KEY_ALIAS/_KEY_PASSWORD` ký release bằng upload key Play. Thiếu biến thì giữ lan-test như cũ.

- `HudLink.kt` (phòng Backend, chủ phần ChatGPT cần review): kết nối HUD Bluetooth tự hồi phục khi treo.
  - Nối thẳng quá 20 s chưa lên → bỏ, nối lại (trước chờ Android tự báo lỗi 133, có máy ~30 s hoặc treo).
  - Đã nối nhưng dò dịch vụ không trả trong 12 s, hoặc `discoverServices()` trả false → nối lại sau 2 s (trước treo vĩnh viễn ở "Đang nối HUD…").
  - Dò dịch vụ lỗi (status ≠ 0) hoặc không thấy dịch vụ 4556d001 → nối lại sau 2 s; chỉ báo "cần firmware mới" (chờ 60 s) khi dò thành công mà thiếu kênh 4556d005. Trước đó mọi lỗi dò đều bị chờ 60 s với thông báo sai.
  - Ghi lỗi liên tiếp 20 lần (~6 s) → bỏ kết nối, nối lại (kênh chết mà Android chưa báo mất nối).
  - autoConnect (sau 3 lần lỗi) giữ nguyên: chờ HUD bật nguồn không giới hạn.

## Kiểm thử (máy build Windows)
- `gradlew.bat assembleDebug testDebugUnitTest`: BUILD SUCCESSFUL. Layout Lab 24/24 PASS; `:app` chưa có unit test.
- `LANE_VERSION_CODE=329 gradlew.bat :app:bundleRelease :layoutlab:bundleRelease` (online, có lint): BUILD SUCCESSFUL.
  - `android-adas/app/build/outputs/bundle/release/app-release.aab` 43 730 537 byte, SHA-256 c5ddddd41db7af98bf9271678e22dda05c7de57f29f7cfa0f482fd1fb098a6d2, versionCode 329, **ký lan-test** (không có upload key trên máy build) → không upload Play được.
  - `android-adas/layoutlab/build/outputs/bundle/release/layoutlab-release.aab` 660 992 byte, SHA-256 c5862c82…4b73a8, **chưa ký**.
- Sau sửa HudLink (9f2973e): `LANE_VERSION_CODE=330 gradlew.bat :app:bundleRelease` BUILD SUCCESSFUL, app-release.aab 43 730 907 byte, SHA-256 588e41e9…f59d36, vẫn **ký lan-test**.
- Sửa theo review Thìn (P1 HudLink): lớp `HudWriteHealth` đếm riêng ghi bị từ chối (20 lần) và ghi có phản hồi lỗi/quá hạn (6 lần, mỗi lần ghi tính đúng 1 lần, callback muộn bỏ qua); chỉ phản hồi thành công mới xoá đếm; ghi không phản hồi gửi được chỉ xoá đếm "bị từ chối". `HudWriteHealthTest` 8/8 PASS (gồm ca 20 lần status 133 → nối lại).
- Sửa theo review Tí (callback đến muộn bị gán nhầm lượt ghi): `HudWriteHealth` giữ hàng FIFO các lần ghi đang chờ `onCharacteristicWrite` (cả A1 không phản hồi). Android gọi callback cho mọi lần ghi đã gửi, đúng thứ tự gửi, nên callback đến thì lấy đầu hàng: callback muộn của A1 (đã mở khoá bằng hẹn 80 ms) hay của D1 đã quá hạn không còn xoá đếm/mở khoá lần ghi mới. Hẹn 80 ms/1500 ms chỉ mở khoá nếu đúng thẻ lần ghi mới nhất. Ghi CCCD camera dùng cờ `descBusy` riêng. Hàng chờ > 16 (callback bị mất) → nối lại. `HudWriteHealthTest` 12/12 PASS, gồm mô phỏng HudLink đúng 2 thứ tự reviewer tái hiện (A1 muộn + D1 133 ×20 → nối lại sau 6 vòng; 4×133 + quá hạn #5 + thành công muộn #5 + 133 #6 → nối lại).
- `app`/`layoutlab` build.gradle.kts: đặt bất kỳ biến `*_UPLOAD_*` nào mà thiếu biến hoặc sai đường dẫn khoá → build dừng (đã thử 2 ca, exit 1 đúng thông báo).
- AAB vc331 sau sửa review: 43731707 · ce711e3e7a886d408b6fa1fcf3614aea5bc9d09c3b72bf3940df04677b3f5dbd *android-adas/app/build/outputs/bundle/release/app-release.aab, vẫn ký lan-test.
- Theo review Sửu (soát 8307bfb, đã được 7599bc3 sửa) — thêm kiểm thử ngay tại lớp kết nối: tách khoá busy/ưu tiên gói/hẹn 80 ms–1500 ms/đếm lỗi khỏi `HudLink` sang `HudWriter.kt` (thuần Kotlin, HudLink cấp Handler, writeCharacteristic, drop). Hẹn giờ gắn phiên kết nối (`epoch`), phiên cũ bị bỏ. `HudWriterTest` 5/5 với luồng chính giả + GATT giả cấm ghi chồng + drop giả (đóng, đổi gatt, hẹn nối lại): đúng 2 thứ tự reviewer (A1 muộn + D1 133 → đóng + hẹn nối lại sau 6 vòng; 4×133 + quá hạn #5 + thành công muộn #5 + 133 #6 → đóng + hẹn nối lại), luồng bình thường 100 lần ghi không ngắt, 20 lần bị từ chối → nối lại, sự kiện phiên cũ bị bỏ. Thử đột biến: gán callback cho lượt mới nhất (cách cũ) → 2 ca reviewer FAIL; bản thật PASS. Tổng :app 17/17.
- Theo review Tí (connectGatt trả null → văng ở nối thẳng / dừng thử ở autoConnect): `HudLink.connect` mở phiên qua `HudRetry.open` (null hoặc ném lỗi → `drop` "Không mở được kết nối HUD, thử lại…", hẹn 3 s, return trước canh gác). Mọi hẹn nối lại đi qua `HudRetry` (luôn đúng 1 hẹn chờ, hẹn mới thay hẹn cũ; `stop` huỷ, runnable cũ có chạy cũng không làm gì). `HudRetryTest` 7/7: null nối thẳng không văng + đúng 1 hẹn, null autoConnect (sau 3 lần lỗi) vẫn hẹn tiếp, ném SecurityException như null, có GATT lại thì nối + canh gác, drop dồn chỉ giữ 1 hẹn, stop huỷ hẹn. :app 24/24, Layout Lab 24/24.
- AAB vc334 (bản mới nhất, sau sửa connectGatt null): 43735463 byte · SHA-256 a4832f93781ef8605b8cfd657a9531856c34bb7a8919ef038dbab170885a591e, ký lan-test.
- AAB vc333 (sau tách HudWriter): 43733482 byte · SHA-256 a80e8b669df200065978cbb363df92e9501083044fba1b8bf527f021a93db7a1, ký lan-test.
- AAB vc332 sau sửa review Tí: 43732338 byte · SHA-256 e79144e5ceb5b45d85febf1f29050f9c9ef03471d8ee1d4d5d09efc31694bd22, vẫn ký lan-test.
- APK debug `app-debug.apk` 48 MB build được. CHƯA cài máy/xe, CHƯA DHU. Build thành công ≠ test thực địa.

## Chạy thử trên máy ảo màn xe (18/12, theo CEO "gửi kèm .aab + ảnh/video")
- Máy ảo `VF7_2_3_Screen` (2560×1600, Android 13 x86_64, `-gpu swiftshader_indirect -no-window`; chế độ GPU host bị văng 139). Ảnh máy ảo không chạy được arm64 nên build tạm debug `abiFilters x86_64` (KHÔNG commit, đã trả `build.gradle.kts` về như cũ); chỉ 2 thư viện x86_64 có trong gói nên AI/ffmpeg không chạy trên máy ảo, chỉ kiểm giao diện.
- Kết quả: mở app không văng (logcat crash rỗng). Camera toàn màn, **không còn cửa sổ nổi**. Nút ◫ chia camera | bản đồ (“Chưa dẫn đường / Đang chờ GPS…”). Cài đặt > Hiển thị chỉ còn “Chia đôi màn”, đã mất 2 công tắc PiP/Bản đồ góc. HUD “chưa nối” (máy ảo không có kính).
- Ảnh + video (không commit, nằm trong `android-adas/app/build/bao-cao/`): `1-camera-toan-man.png`, `2-chia-man-ban-do.png`, `3-cai-dat.png`, `4-cai-dat-hien-thi.png`, `thu-may-ao-man-xe.mp4` (45 s), kèm bản sao `EVCarHUD-LANE-vc334-ky-lan-test.aab` (SHA-256 a4832f93…885a591e).
- Test lại: `gradlew.bat assembleDebug testDebugUnitTest` BUILD SUCCESSFUL, app 24/24, Layout Lab 24/24.
- Chưa có: kính HUD thật, Android Auto/DHU, upload Play, xe.

## Để có AAB lên Play (CEO / người giữ upload key)
```bat
cd android-adas
set LANE_UPLOAD_STORE_FILE=<đường dẫn upload key>
set LANE_UPLOAD_STORE_PASSWORD=...  & set LANE_UPLOAD_KEY_ALIAS=...  & set LANE_UPLOAD_KEY_PASSWORD=...
set LANE_VERSION_CODE=<lớn hơn bản cao nhất trên Play>
gradlew.bat :app:bundleRelease
```
Upload vào **Internal testing** của app `com.evcarhud.adas`. Layout Lab dùng `LAYOUTLAB_UPLOAD_*` + app record riêng `com.evcarhud.layoutlab`.

## Giới hạn
- Rủi ro 16 KB (viec-2-aa-play-plan mục 8): ffmpeg/javacpp/onnxruntime4j_jni căn 4 KB → Play có thể chặn AAB LANE. Chưa thử upload.
- Layout Lab là app điện thoại, **không hiện trên màn xe Android Auto** (AA chỉ cho template được duyệt). Cài từ Play chỉ test trên điện thoại/tablet.
- "Kết nối": đã làm mạng log 4G (CloudLog) và tự nối lại kính HUD Bluetooth (HudLink + HudWriteHealth). Wi-Fi cam và Android Auto chưa đụng.
- Chưa claim Issue/PR trên GitHub trong phiên này.

## Rollback
`git revert` commit sửa của Việc #6; muốn bỏ nền thì revert 2 merge commit (V228, Layout Lab).
