# Lịch Gia Đình Widget (`thanhsusan/LichGiaDinhWidget`)

Widget Android siêu nhẹ hiển thị Âm Dương lịch, Ngày Kiêng Cữ (`.ics`), Lịch Giỗ gia đình (nhập Word/Excel), Lịch Bóng Đá 2 ngày từ `bongda24h.vn` và Khung ảnh bo góc / QR Bank.

## 1. Sửa cấu hình từ xa (*KHÔNG cần build lại APK*)
Chỉ cần chỉnh sửa trực tiếp trên GitHub rồi bấm nút **☁ Đồng bộ Cấu hình từ xa** trong App (hoặc đợi app tự đồng bộ):
- `remote/config.json`:
  - `teamShortNames` / `channelShortNames`: thêm tên đội bóng hoặc kênh phát sóng viết tắt mới.
  - `bongda24hUrl` / `jsonFeedUrl`: đổi URL hoặc trỏ sang feed JSON dự phòng nếu trang nguồn thay đổi.
  - `remoteIcsVersion` + `remote/lich_kieng_cu.ics`: tăng `remoteIcsVersion` lên `+1` khi cập nhật lịch Kiêng Cữ mới (2028, 2029...).
  - `announcement`: thông báo ngắn hiển thị trong màn hình cài đặt của app.

## 2. Phát hành bản APK mới (*Tự cập nhật 1 chạm trong App*)
Chạy script PowerShell:
```powershell
.\scripts\publish_release.ps1 -VersionCode 4 -VersionName "3.1.0" -ReleaseNotes "Mô tả bản cập nhật"
```
Script sẽ tự động:
1. Tăng `versionCode` / `versionName` trong `app/build.gradle.kts`
2. Chạy unit test + build APK Release ký bằng `keystore/release.jks`
3. Cập nhật `remote/version.json`
4. Push code lên nhánh `main` và tạo GitHub Release mới đính kèm file `.apk`

> **Lưu ý bảo mật:** Thư mục `keystore/` và file `keystore.properties` nằm trong `.gitignore`, tuyệt đối chỉ lưu cục bộ trên máy tính để bảo vệ chữ ký phát hành cài đè của ứng dụng.
