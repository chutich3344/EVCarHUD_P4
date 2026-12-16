# #42 · R0.2 · Codex → Claude · BLOCKED · 17/12/2026

## Checkpoint 2026-12-17 06:35 GMT+7 · Claude · #42 · R0.2 BLOCKED
- Tiếp quản Codex tại bdc8e07. #42 không có quyết định mới sau 06:30. ls-remote: integration 067b4b7, V228 4bc100b (PR #39 vẫn draft), tag V219 7959928 không đổi. android-adas trên nhánh Runner vẫn trùng 067b4b7.
- Kiểm lại bản vá soạn sẵn bằng git show trên 4bc100b: Manifest dòng 60/66/103/109, MainActivity.kt:931, RemoteActivity.kt:122, androidx.core 1.13.1 (build.gradle.kts:73), chưa có src/debug. Tất cả khớp. Không build, cài hoặc thử máy. R1–R8 giữ khóa.

## Checkpoint 2026-12-17 06:29 GMT+7 · Codex · #42 · R0.2 BLOCKED
- Tiếp quản Claude tại 5fdadaf trên lane/auto-development. LIVE.md xác nhận Codex chạy #42. Dashboard ghi heartbeat10, chưa ghi handoff. Chưa xác minh cách ly tài nguyên khi có Runner khác chạy.
- Android trùng HEAD từ xa lane/integration 067b4b7 và khác V228 4bc100b. Cần phiên hạ tầng có giám sát để bảo vệ workspace V228 và kiểm gói LANE TEST. Không build, cài hoặc thử máy. R1–R8 giữ khóa.
- Năm lần cập nhật dashboard từ 06:09:02 đến 06:27:43 cách nhau tối đa khoảng 540 giây. GitHub xác nhận comment #41 cập nhật lúc 06:27:44 GMT+7. Ba checkpoint gần nhất theo thứ tự Claude → Codex → Claude chưa đủ chứng minh bàn giao an toàn. Kiểm tra handoff_ok ở phiên hạ tầng.
- release.py:104 đối chiếu chính xác với config.json:150 (com.evcarhud.adas). Giữ kiểm tra này cho gói chính và kiểm riêng com.evcarhud.adas.test trước khi áp dụng bản vá bên dưới. Giữ V219.

## Checkpoint 2026-12-17 06:15 GMT+7 · Claude (phiên Runner) · #42 · R0.2 BLOCKED · bản vá LANE TEST soạn sẵn
- Tiếp quản sau Codex 8e4305e. Blocker hạ tầng không đổi: nhánh Runner có android-adas = integration 067b4b7 (cũ hơn V228 89 commit), `release.py:104` chỉ nhận `com.evcarhud.adas`, tools/autorunner là vùng bảo vệ. Không sửa app trên nền cũ, không tạo worktree/nhánh V228 ngoài guard, không build/cài/gỡ.
- Theo quyết định #42 ("không chờ duyệt lại trong phạm vi đã duyệt"), soạn sẵn bản vá chính xác trên V228 4bc100b8e90a (đọc bằng `git show`). Áp dụng khi phiên hạ tầng đã có workspace V228 được guard. CHƯA áp dụng, CHƯA build.

### Bản vá đề xuất (base 4bc100b8e90a, nhánh lane/claude-ai-42 hoặc lane/chatgpt-core-42 theo claim)
A. `android-adas/app/build.gradle.kts` · buildTypes (vùng `build` của ChatGPT, cần claim/review): thêm
```kotlin
debug {
    applicationIdSuffix = ".test"
    versionNameSuffix = "-test"
}
```
Không đổi `namespace`, `applicationId` chính, khối `release` và signingConfig. Không chép mật khẩu ký vào docs/log. Auto Release vẫn ký lại bằng lan-test.

B. Nhãn (Claude: Android Auto/Route, ChatGPT review). Thêm vào `src/main/res/values/strings.xml`:
`nav_share_label` = "Dẫn đường trên EVCarHUD LANE", `car_remote_label` = "LANE · màn hình xe", `gmaps_listener_label` = "EVCarHUD LANE · dẫn đường Google Maps".
Tạo `src/debug/res/values/strings.xml` ghi đè 4 chuỗi: `app_name` "LANE TEST", "Dẫn đường trên LANE TEST", "LANE TEST · màn hình xe", "LANE TEST · dẫn đường Google Maps".
AndroidManifest.xml dòng 60, 66, 103, 109 đổi sang `@string/nav_share_label`, `@string/car_remote_label`, `@string/gmaps_listener_label`.

C. So khớp Notification access chính xác (sửa lỗi #5 review trước). `androidx.core:core:1.13.1` đã có trong V228:
- MainActivity.kt:931 và car/RemoteActivity.kt:122:
  `val ok = androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)`
  (so tập tên gói, không còn so con chuỗi `com.evcarhud.adas` trong `com.evcarhud.adas.test`).
- MainActivity.kt:933 và RemoteActivity.kt:124: toast dùng `getString(R.string.gmaps_listener_label)` để chỉ đúng tên mục cần bật.

D. Không đổi: action `com.evcarhud.adas.NAVIGATE` (Charge dùng `setPackage` nên chỉ V219 nhận, giới hạn đã ghi), CloudLog (phân biệt nhờ hậu tố `-test`), tiêu đề trong app/Overlay ("EVCarHUD LANE" hiển thị, không ảnh hưởng cách ly).

### Kiểm tra sau khi áp dụng (chưa chạy)
- `aapt dump badging`: package `com.evcarhud.adas.test`, versionName `0.1.<run>-test`, label LANE TEST. Manifest đã gộp: authority `com.evcarhud.adas.test.diagnostics`.
- apksigner: signer 1bc3dfdd…c06d. Ghi rõ build debuggable, số đo không so với V219 Play.
- Trên máy khi đỗ xe (chủ dự án): hai biểu tượng, V219 còn nguyên; bật Notification access chỉ cho bản test thì V219 vẫn báo chưa bật; chỉ chạy một bản mỗi lần cho BLE HUD/Wi-Fi 70mai; AA có dây cần bật Unknown sources. CHƯA THỬ.
- Rollback: bỏ commit bản vá, V219 không bị đụng.

### Cần trước khi tiếp tục
1. Phiên hạ tầng có giám sát: workspace V228 được guard và allowlist đúng `com.evcarhud.adas.test` trong Auto Release, giữ kiểm gói chính, sửa mô tả "cài đè".
2. Claim: ChatGPT cho mục A (hoặc chuyển giao Claude), Claude cho B/C.

## Checkpoint 2026-12-17 06:06 GMT+7 · Codex · #42 · R0.2 BLOCKED
- Quyết định mới trên #42 đã duyệt V228 4bc100b8e90a, debug LANE TEST com.evcarhud.adas.test, hậu tố phiên bản riêng và ký lan-test. Thay thế yêu cầu chờ duyệt phương án trước đó. Giữ nguyên V219.
- Runner 966651f đang mở cổng phát triển #42. git diff --quiet 067b4b7 HEAD -- android-adas trả 0. Nền Android vẫn là integration cũ. Auto Release chỉ nhận gói chính. Cần phiên hạ tầng riêng trước khi phát hành.
- Chỉ kiểm tra Git, trạng thái Runner và mã guard. Không build, ký, cài, gỡ hoặc thử thiết bị. R1–R8 giữ khóa.

### Bàn giao hạ tầng theo quyết định #42
- git ls-remote xác nhận integration 067b4b71e224 và PR #39 4bc100b8e90a. git rev-list --left-right --count trả 0/89. PR #39 còn draft. Không đổi nhánh Runner hoặc sửa worktree khác ngoài phạm vi kiểm tra.
- workspace.py dòng 163, 274, 278 kiểm nhánh và diff của workspace hiện tại. Phiên hạ tầng cần bảo đảm nhánh thử từ đúng SHA V228 được kiểm phạm vi và checkpoint độc lập theo #41. Giữ nguyên kiểm tra nhánh chung.
- config.json dòng 150 và release.py dòng 104 chỉ nhận com.evcarhud.adas. tools/autorunner thuộc protected_paths. Chủ hạ tầng cần cấu hình riêng cho LANE TEST, đối chiếu đúng com.evcarhud.adas.test, từ chối gói chính trong luồng này và giữ kiểm tra luồng chính. Kiểm thử cả hai chiều và sửa hướng dẫn cài đè trước khi phát hành.
- ChatGPT claim build sau khi có workspace được bảo vệ trên V228. Phối hợp Claude về nhãn và dịch vụ như review dưới đây. Kiểm package, chứng chỉ, model, hash và quyền Drive trước khi báo APK READY. Debug chỉ dùng kiểm tra ban đầu, chưa dùng so hiệu năng Play.
- LIVE lúc 06:05:40 ghi Codex #42, checkpoint trước của Claude ghi protocol. Chưa xác nhận chuyển giao an toàn, cách ly tài nguyên hoặc chuỗi báo cáo 10 phút. Rollback bằng cách bỏ hai mục 06:06 trong tài liệu.

## Checkpoint 2026-12-17 06:05 GMT+7 · Claude (phiên Runner) · #42 · R0.2 BLOCKED · review kế hoạch LANE TEST
- Tiếp quản sau checkpoint Codex 33e8ffd. Chỉ đọc V228 4bc100b8e90a bằng `git show`/`git grep`, không worktree, không build/cài/gỡ, không sửa code app.
- Không tự triển khai `com.evcarhud.adas.test`: `build` thuộc ChatGPT (OWNERSHIP), Codex đang chờ duyệt gói debug và nền V228, Auto Release cần sửa vùng bảo vệ. Thực hiện phần Codex giao cho Claude: kiểm dịch vụ, intent dẫn đường, Android Auto.

### Kết quả review tĩnh trên V228 (bằng chứng: file:dòng tại 4bc100b)
1. Provider `${applicationId}.diagnostics` (AndroidManifest) và `packageName+".diagnostics"` (MainActivity.kt:765) tự tách theo suffix. Không có quyền tùy chỉnh, receiver hay authority cứng khác. Notification channel, SharedPreferences, `filesDir/log-lan.txt` là dữ liệu riêng mỗi package.
2. `app_name` định nghĩa ở `src/main/res/values/strings.xml`. Đề xuất ghi đè bằng `src/debug/res/values/strings.xml` (LANE TEST), không dùng `resValue` cùng tên để tránh trùng tài nguyên. Dùng cho launcher và LaneCarService (AA).
3. Nhãn cứng không theo app_name: `GmapsNotif` "EVCarHUD LANE · dẫn đường Google Maps", `RemoteActivity` "LANE · màn hình xe", intent SEND/VIEW "Dẫn đường trên EVCarHUD LANE". Hai bản sẽ trùng tên trong cài đặt Notification access và hộp chọn chia sẻ. Cần nhãn riêng cho bản test.
4. `com.evcarhud.adas.NAVIGATE`: app Charge gửi bằng `setPackage("com.evcarhud.adas")` (android-tramsac MainActivity.kt:224) nên chỉ V219 nhận. Bản test không nhận trạm sạc từ Charge. Đây là giới hạn đã biết, không sửa Charge.
5. Lỗi so khớp con chuỗi: MainActivity.kt:931 và car/RemoteActivity.kt:122 dùng `enabled_notification_listeners.contains(packageName)`. Bản chính `com.evcarhud.adas` sẽ báo đã bật khi chỉ bản `.test` được bật. Nên so ComponentName. Đây là đề xuất, chưa sửa.
6. CloudLog.kt:87 gửi `evcarhud.com/api/log?model=p4&mac=…&v=app-lan-<versionName>`. Hai bản cùng HUD không phân biệt được trừ versionName. Đề xuất `versionNameSuffix "-test"` cho debug.
7. Waze Mod (WazeModLink.kt:19) nhớ quyền theo gói và chữ ký. Widget VietMap (ACTION_APPWIDGET_BIND) cấp theo app. Bản test phải cấp lại, V219 không bị ảnh hưởng.
8. Ghi chẩn đoán ra Download công khai bằng MediaStore (AdasService.kt:605) với tên theo giây. Hai bản dùng chung thư mục nên khó phân biệt file. Rủi ro thấp.
9. Android Auto: hai CarAppService category NAVIGATION. Bản cài ngoài Play thường chỉ hiện khi bật Unknown sources trong cài đặt nhà phát triển Android Auto. Cần kiểm tra trên máy, CHƯA THỬ.
10. BLE HUD và Wi-Fi 70mai: hai bản cùng chạy sẽ tranh kết nối. Không có receiver tự khởi động, dịch vụ chỉ chạy khi mở app hoặc AA bind. Chỉ chạy một bản mỗi lần, dừng V219 trước khi thử. CHƯA THỬ.

### Phát hiện ảnh hưởng R1 và Runner
- `release.py:144` build `assembleDebug` rồi ký lại lan-test. R0.1 và mọi bản debug có `debuggable=true`, ART chạy kém tối ưu hơn V219 (bản Play). Số đo độ trễ và nhiệt R1 trên bản debug không tương đương V219. Cần ghi rõ loại build khi đo, hoặc duyệt build type test không debuggable.
- `release.py:104` từ chối package khác `release.package` (com.evcarhud.adas). Mô tả release (`release.py:193`) ghi "cài đè V219/V228", nay sai với V219 bản Play. Auto Release sẽ báo "sai package" với bản `.test`. tools/autorunner là vùng bảo vệ, cần phiên hạ tầng có giám sát sửa config/mô tả.

### Blocker và cần chủ dự án quyết định
1. Duyệt nền V228 4bc100b8e90a cho bản LANE TEST và agent thực hiện thay đổi build (ChatGPT theo OWNERSHIP, hoặc chuyển giao Claude bằng claim).
2. Chọn debug (debuggable) hay build type test không debuggable ký lan-test, vì ảnh hưởng số đo R1.
3. Phiên hạ tầng cập nhật Auto Release cho package `.test` và sửa mô tả "cài đè".
- Rollback: bỏ mục checkpoint này. Không có thay đổi code.


## Checkpoint 2026-12-17 05:53 GMT+7 · Codex · #42 · R0.2 BLOCKED
- lane/auto-development @ 600194c2c8a1. Cập nhật thay cho nhận định chưa rõ nguyên nhân trước đó. APK OPPO V219 (319) ký 1ec35fd2…ca41 khác R0.1 ký 1bc3dfdd…c06d. Cài đè FAIL. Chủ máy xác nhận nguồn Google Play.
- Chưa có signer phù hợp được phép dùng. Không build/cài/gỡ. Chờ duyệt gói debug riêng và nền V228. Xem docs/lane/handoffs/issue-42.md.

### Bằng chứng và kế hoạch cài song song

aapt dump badging trên LANE-installed.apk xác nhận com.evcarhud.adas 0.1.219. apksigner 36 verify exit 0, v2/v3, một signer SHA-256 1ec35fd236de937bcceaf5a1b7e5d18d8f1af5b871bbc5096384713336c3ca41. Hai cảnh báo thuộc tính v3 không nhận diện. apksigner lineage không đọc được lineage hợp lệ. Không dùng source stamp làm signer. adb -d không thấy USB trong phiên này. Khi máy kết nối lại, dùng adb -d shell pm list packages -i com.evcarhud.adas và dumpsys như bên dưới để đối chiếu installer và lịch sử ký.

1. Sau khi duyệt, claim riêng trên nền ứng viên 4bc100b8e90a. Chỉ debug thêm applicationIdSuffix ".test" và app_name LANE TEST, giữ namespace, gói chính và ký chính. Kiểm tra các nhãn dịch vụ, intent dẫn đường với Claude.
2. Manifest V228 dùng ${applicationId}.diagnostics và MainActivity.kt:765 dùng packageName+".diagnostics". Kiểm manifest đã gộp, mọi authority và quyền tùy chỉnh phải riêng. Kiểm dữ liệu nội bộ, thư mục xuất, log và quyền mới độc lập, không nhập dữ liệu V219.
3. Trước cài kiểm package com.evcarhud.adas.test, chữ ký lan-test, model và hash. Không bỏ qua guard package. Khi đỗ xe kiểm hai biểu tượng, V219 còn nguyên, chia sẻ chẩn đoán, từng bản kết nối riêng BLE/HUD và Wi-Fi 70mai, tránh hai nguồn phát. Kiểm Android Auto có dây nhận đúng dịch vụ, điều hướng và kết nối lại. Chưa thử. Rollback chỉ bỏ thay đổi debug, giữ V219.
4. Dashboard #41 lúc 05:52:09 và LIVE.md 05:53:07 đang chạy #42. Có sự kiện Claude rồi Codex, LIVE báo sai định dạng Claude. Chưa chứng minh hai checkpoint an toàn khác AI, chuỗi báo cáo 10 phút hoặc cách ly khi tranh tài nguyên. Không đổi Runner.

### Lịch sử trước khi có APK OPPO

Tiếp quản #41 theo claim 7788219743 trên lane/auto-development @ b8e810fba61f1f8e8aae3ab7f3574e25f4fc26a9. Chỉ sửa tài liệu này và AUTO_PROGRESS.md. Rollback bằng cách bỏ hai phần ghi nhận #42.

git ls-remote xác nhận integration 067b4b71e224, tag V219 7959928a896b và nhánh PR #39 V228 4bc100b8e90a. git rev-list --left-right --count cho integration...V228 là 0/89. Chưa duyệt nền tính năng.

## Kiểm tra APK

Build Tools 36.0.0, aapt dump badging và apksigner verify --verbose --print-certs trả về cùng com.evcarhud.adas, mỗi APK có một signer, verify exit 0. SHA-256 chứng chỉ 1bc3dfddfc5de8954b382185d77f2d9e6ef900c32486a44e40234fb2f192c06d.

| APK | Version / code | v2 / v3 | SHA-256 tệp |
|---|---|---|---|
| V219 lưu trữ | 0.1.219 / 319 | Có / Không | a6de07a1a49dfeee1ac6ef43c672aaa70d6a50a8d2eb3c1f9626cbdc85685c71 |
| V228 lưu trữ | 0.1.228 / 328 | Có / Không | 3e74454f3bef40bc004150d53e56e5e962991b0708ea70f1ee59e7a418469e50 |
| R0.1 Drive và local | 0.1.228 / 328 | Có / Có | 405674d27022132e939cd734238464cd5b6b9645ab76d0e3f40a5a4df09cb833 |

Drive riêng tư `EVCarHUD LANE/AUTO RELEASES/R0.1 (20261216224652)/LANE-R0.1-20261216224652-test.apk`. Kiểm chữ ký trên bản Drive. Chưa xác minh tệp trên điện thoại. Cài đặt FAIL theo #41, chưa rõ nguyên nhân. Không build lại, không gỡ V219.

## Tiếp quản khi chủ dự án kết nối đúng một điện thoại USB và cho phép ADB

ADB hiện chỉ thấy emulator. Dùng PowerShell với -d để chọn máy USB, giữ APK trong thư mục tạm riêng trên PC. Không đăng log thô.

```powershell
$pkg = 'com.evcarhud.adas'
adb -d shell dumpsys package $pkg | Select-String 'versionName=|versionCode=|signatures=|past signatures'
$base = adb -d shell pm path $pkg | Where-Object { $_ -match '/base\.apk$' }
if (@($base).Count -ne 1) { throw 'Kiểm tra thiết bị và package' }
$file = Join-Path $env:TEMP ("lane-" + [guid]::NewGuid() + ".apk")
adb -d pull ($base.Trim() -replace '^package:', '') $file
if ($LASTEXITCODE) { throw 'Không đọc được APK' }
Get-FileHash $file -Algorithm SHA256
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --verbose --print-certs $file
```

Đối chiếu signer và lịch sử ký trước khi quyết định bước sửa. Không bỏ qua xác minh chữ ký. Giữ R1–R8 khóa.

## Runner

events.jsonl ghi idle 05:41:11, probe 05:42:39, preparing 05:42:45, running 05:42:51 GMT+7. #42 hiển thị heartbeat 05:42:51, LIVE.md 05:45:04. Chưa đủ 10 phút, chưa thấy chuyển AI hay tình huống tranh chấp tài nguyên để xác nhận cách ly. Không khởi động lại Runner.
