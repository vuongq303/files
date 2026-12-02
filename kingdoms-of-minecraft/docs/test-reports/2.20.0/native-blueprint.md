# Kiểm thử menu Xây dựng trong Minecraft

Minecraft Client và Dedicated Server độc lập cùng chạy JAR `2.20.0` có SHA-256 `da48478f967bdb2742607257757965140cb3523d9143d33a300131a6bb225f2d`. Môi trường dùng Minecraft Java 26.3, JDK 25, Fabric API `0.167.0+26.3`, Loader `0.20.0` ở máy khách và `0.20.1` ở máy chủ. Client sử dụng `vi_vn` và OpenGL phần mềm. Server báo `Done`, máy khách kết nối qua localhost, cả hai tiến trình lưu và thoát với mã 0.

Người chơi ở chế độ Sinh tồn trên bản sao của một vương quốc đã có. Một mod thử nghiệm riêng trên server dùng để bổ sung vật phẩm vào kho trong lúc menu đang mở và đối chiếu số liệu. Các thao tác chọn bản thiết kế, chọn block trong thế giới, xoay, hủy và xác nhận đều chạy qua Que Chỉ Huy trên Minecraft Client. Mod thử nghiệm nằm ngoài JAR bàn giao.

- **Kho cập nhật trong cùng màn hình.** Xưởng làm cung tên hiển thị đủ 14 loại nguyên liệu trên hai trang, mỗi dòng có icon và tên vật phẩm Minecraft bằng tiếng Việt. Khi bổ sung vật phẩm, `Đá cuội 0/67` đổi từ đỏ sang `67/67` màu xanh mà giữ nguyên màn hình. `Mũi tên 0/1` vẫn màu đỏ. Cả bảy dòng trên trang hai chuyển sang xanh. [Ảnh nguyên liệu](blueprint-materials.webp)
- **Chọn vị trí và xác nhận.** Vị trí `(56, -60, 22)` nằm ngoài lãnh thổ đã đăng ký. Bản xem trước nhận hướng `90°`. Bảng xác nhận chỉ có tên, tọa độ, hướng và hai nút **Huỷ** và **Xác nhận**. Chọn **Huỷ** quay lại vị trí đã chọn. [Ảnh bảng xác nhận](blueprint-confirm.webp)
- **Thanh toán.** Khi thiếu một mũi tên, máy chủ báo kho thiếu nguyên liệu, giữ nguyên toàn bộ 13 loại nguyên liệu trong kho và chưa tạo dự án. Sau khi thêm đúng một mũi tên, lần bấm xác nhận kế tiếp tạo một dự án tại đúng vị trí và hướng với đủ 14 loại nguyên liệu trong phần dành riêng. Kho chung còn trống và dự án được lưu với 0 bước thi công tại thời điểm đối chiếu.

Ở cỡ giao diện đã thử, dòng báo lỗi hiển thị lý do thiếu nguyên liệu và rút gọn phần cuối. Di chuột vào dòng để đọc trọn thông báo.
