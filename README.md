# Mượt GPU

Ứng dụng Android dùng **root**, **Shizuku** hoặc **Shizuku Next** để chỉnh riêng cho từng app/game những thứ giúp giảm tải GPU và chơi mượt hơn. Giao diện Material 3, màu lấy theo hình nền.

> Trạng thái: bản đầu (0.1.0), **chưa được chạy thử trên máy thật**. Code chưa từng được biên dịch trong môi trường viết ra nó, nên workflow GitHub Actions trong repo là lần build đầu tiên. Nếu build báo lỗi, mở log Actions và sửa theo.

## Làm được gì

| Tính năng | Cách hoạt động | Ghi chú |
| --- | --- | --- |
| **ANGLE theo từng app** | Ghi `angle_gl_driver_selection_pkgs` / `angle_gl_driver_selection_values` trong `Settings.Global` (`default` / `angle` / `native`) | Gộp vào danh sách hiện có, không xoá mục của app khác |
| **Kiểm tra ANGLE trước khi dùng** | Tìm `libEGL_angle.so` và `libGLESv2_angle.so` trong các thư mục hệ thống và trong APK ANGLE, đọc `ro.gfx.angle.supported`, kiểm tra Vulkan 1.1+ | Báo **Hỗ trợ** hoặc **Không hỗ trợ**. Không hỗ trợ thì các nút ANGLE bị khoá và lệnh ghi bị chặn |
| **LOD texture 1 đến 4 (ANGLE)** | Ghi cờ `forceTextureLodOffset1..4` kèm `disableAnisotropicFiltering` vào thuộc tính `debug.angle.feature_overrides_enabled`, đồng thời chọn ANGLE cho app đó | Làm texture mờ đi để nhẹ GPU. Cách làm lấy từ tính năng Texture quality của GameSpace, tên cờ khớp với mã nguồn ANGLE. Thử nghiệm, xem phần dưới |
| **Giảm độ phân giải render** | `cmd game set --downscale 0.3…0.9` rồi `cmd game mode custom` | Cách gần nhất để giảm tải GPU mà không sửa game |
| **Giới hạn FPS** | `cmd game set --fps 30/45/60/90` | Tuỳ ROM và game có tôn trọng hay không |
| **Game mode** | `cmd game mode battery / standard / performance` | |
| **Khôi phục** | Gỡ mục ANGLE và `cmd game reset <gói>` | |

### Về LOD texture
- **Thuộc tính dùng chung, mất khi khởi động lại.** `debug.angle.feature_overrides_enabled` áp cho mọi app đang chạy ANGLE, không riêng một app, và `debug.*` bị xoá sau mỗi lần boot. App ANGLE vẫn được giữ trong `Settings.Global`, nên sau khi khởi động lại hãy mở app và bấm **Áp dụng** lại để có LOD.
- **Mức nào đang có hiệu lực?** App được áp dụng sau cùng quyết định. Khi gỡ LOD của một app, cờ chỉ bị xoá nếu app đó từng dùng LOD và không còn app nào khác dùng, để không phá cờ do công cụ khác đặt. Cờ khác trong thuộc tính luôn được giữ.
- **Cần ANGLE chạy bằng Vulkan** và có hiệu lực ở lần mở game sau (mặc định app sẽ dừng game sau khi áp dụng).
- **Không tách được nhân vật khỏi nền.** Hệ thống chỉ thấy khung hình và texture, nên LOD làm mờ texture của cả game, cả nhân vật. Muốn chỉ giảm chi tiết nền thì chỉnh trong cài đặt đồ hoạ của game.
- **Chưa kiểm chứng trên máy thật**: cơ chế đọc từ GameSpace và đối chiếu tên cờ với ANGLE, nhưng chưa thử trên máy.

### Những thứ app này không làm
- **LOD riêng cho từng loại vật thể (LOD theo mô hình trong game):** đó là cài đặt bên trong từng game, app không động vào được.
- **ANGLE không đảm bảo nhẹ hơn.** ANGLE dịch OpenGL ES sang Vulkan. Có game chạy tốt hơn, có game tốn CPU hơn hoặc lỗi hình. Hãy thử từng game và dùng nút Khôi phục nếu không hợp.

## Cách dùng

1. Cài APK (lấy ở tab **Actions → Build APK → Artifacts**, hoặc tự build bên dưới).
2. Mở app, xem thẻ **Trạng thái**:
   - **Root:** cấp quyền khi hộp thoại hiện ra (Magisk, KernelSU, APatch đều dùng `su -c`).
   - **Shizuku / Shizuku Next:** khởi động dịch vụ rồi bấm **Cấp quyền Shizuku**. Theo mô tả của người dùng, Shizuku Next giữ cùng tên gói và API với Shizuku gốc nên dùng chung được (chưa kiểm chứng trên máy).
   - Chọn **Tự động** để ưu tiên Shizuku, nếu chưa sẵn sàng thì dùng root.
3. Xem thẻ **ANGLE**: nếu ghi *Không hỗ trợ* thì ROM của bạn thiếu thư viện ANGLE.
4. Chọn app hoặc game, chỉnh, bấm **Áp dụng**. Mặc định app sẽ bị dừng để cấu hình có hiệu lực ở lần mở sau.

Cài đặt ANGLE nằm trong `Settings.Global` nên được giữ sau khi khởi động lại, app không cần chạy nền. Game Mode do `GameManagerService` quản lý, chưa kiểm chứng xem ROM của bạn có giữ cấu hình tuỳ chỉnh sau khi khởi động lại hay không. Nếu mất, mở app và áp dụng lại.

## Build

Yêu cầu: JDK 17, Android SDK 35.

```sh
gradle assembleDebug          # hoặc mở thư mục này bằng Android Studio
gradle testDebugUnitTest      # kiểm tra phần gộp danh sách ANGLE và dựng lệnh
```

APK nằm ở `app/build/outputs/apk/debug/`. Repo chưa kèm Gradle wrapper, Android Studio sẽ tự tạo khi mở dự án.

## Quyền và quyền riêng tư

- Không xin quyền **INTERNET**, app chạy hoàn toàn trong máy.
- Chỉ khai báo `<queries>` để liệt kê app có biểu tượng khởi chạy, cùng Shizuku và gói ANGLE.
- Mọi tên gói đều được kiểm tra bằng regex trước khi ghép vào câu lệnh shell.

## Cấu trúc

```
app/src/main/java/io/github/th8yuu/muotgpu/
  exec/     chạy lệnh qua root (su -c) hoặc Shizuku
  gpu/      mô hình cấu hình, dựng lệnh, kiểm tra ANGLE, áp dụng
  data/     lưu cấu hình theo từng app
  ui/       Compose Material 3
```
