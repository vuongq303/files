# Kiểm thử Que Chỉ Huy trên Minecraft Client và Dedicated Server

Client và server độc lập chạy cùng JAR 2.13.0 có SHA-256 `097f7c93ff8172df090964b37c35cc6de08fe811b7368242c9fa359a1b701bdf`. Cả hai dùng Minecraft Java 26.3, JDK 25 và Fabric API 0.167.0+26.3. Loader phía server là 0.20.1 và phía client là 0.20.0. Client dùng ngôn ngữ `en_us` và OpenGL qua llvmpipe. Server báo `Done`, client đăng nhập, cả hai lưu và thoát với mã 0.

Lượt thử dùng thế giới phẳng mới và người chơi ở chế độ Survival. Lệnh console chỉ dựng các điểm mốc, tạo dân làng mẫu, cấp đúng số ngọc và đọc dữ liệu để đối chiếu. Các thao tác trên Que Chỉ Huy dùng chuột và bàn phím của Minecraft Client thật.

## Thành lập vương quốc

Khi chưa có vương quốc, lần mở Que Chỉ Huy có một nút **Choose two corners**. Chuột trái chọn `(-24, -61, -24)`, chuột phải chọn `(40, -61, 40)`. Đóng giao diện bằng nút × rồi dùng que lần nữa vẫn hiện cùng hai mốc và diện tích 65 × 65, tương ứng 4.225 block². Bấm **Confirm founding the kingdom** một lần mở thẳng trang quản lý `KingdomsQA` với cấp Ruby và một lãnh thổ. Dữ liệu khảo sát tạm được xóa sau khi xác nhận. [Ảnh khảo sát](founding-survey.png)

## Chiêu mộ và chọn nghề

- Một dân làng Vanilla có nghề `minecraft:farmer` và UUID cố định hiện duy nhất nút **Recruit — 10 emeralds**. Một lần bấm trừ đúng 10 ngọc lục bảo, gán tư cách cư dân và huy hiệu Đồng. UUID `[554443211, 554443212, 554443213, 554443214]` còn nguyên. Kiểm tra vùng quanh nhân vật xác nhận chỉ có một dân làng. [Ảnh chiêu mộ](recruit-existing.png)
- Dân làng vừa gia nhập hiện duy nhất nút **Choose profession**. Danh sách nghề gồm hai trang, có nút Back và nút riêng cho từng nghề. Người chơi chọn **Builder** ở trang đầu. Server lưu `resident_career` và `villager_profession_look` là `builder`. Mở lại thấy nghề hiện tại, nút đổi nghề và mục Buildings. Ngoại hình có áo thợ xây màu cam và dụng cụ. [Ảnh chọn nghề](choose-profession.png) · [Ảnh thợ xây](builder-outfit.png)
- Dân làng mẫu thứ hai chọn **Infantry** ở trang kế tiếp. Mở lại thấy nghề Infantry và các lệnh quân sự. Server lưu `infantry`, trạng thái tự trang bị và điểm chờ. Dữ liệu entity không có trường trang bị quân sự sau thao tác chọn nghề. Ảnh trong thế giới ghi nhận trang phục Infantry. [Ảnh lính bộ binh](infantry-outfit.png)

## Blueprint

Một lần bấm **Construction** trong menu chính mở thẳng danh mục thiết kế có 11 trang với hình thu nhỏ và kích thước. Tìm `Fletcher`, chọn **Fletcher’s yard**, rồi dùng **Choose site**. Chuột phải bằng que vào block dưới cửa vào tại `(25, -61, 22)` mở màn hình xem lại vị trí hợp lệ. Bấm **Rotate 90°** cập nhật hướng và hình xem trước. Bấm **Start construction** tạo dự án và mở trang quản lý dự án. [Ảnh danh mục](construction-catalog.png) · [Ảnh xoay bản vẽ](construction-rotated.png) · [Ảnh dự án](construction-project.png)

Sau khi lưu và thoát, `blueprints.dat` chứa đúng một dự án cho `kingdomsofmc:fletcher`, ID `4b930871-b320-4697-9725-6e64d1a0b6af`, tại `(25, -60, 22)`, hướng `CLOCKWISE_90`. Dự án ở trạng thái chờ thợ, với 0 bước đã xây và kho vật liệu trống. Dân làng mẫu được giữ đứng yên để kiểm tra đúng nhân vật khi thao tác chuột. Phạm vi lượt thử là giao diện, trang phục, giao dịch và trạng thái đã lưu.

Nhật ký và toàn bộ ảnh của lượt thử nằm trong fixture `/tmp/kingdom-212-native-menu.Ow3WrS/`.
