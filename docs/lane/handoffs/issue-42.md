# #42 · R0.2 · Codex · BLOCKED · 17/12/2026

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
