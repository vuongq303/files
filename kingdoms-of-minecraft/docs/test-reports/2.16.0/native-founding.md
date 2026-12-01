# Thành lập vương quốc trong Minecraft Client 26.3

Minecraft Client Fabric Loader 0.20.0 kết nối localhost với Dedicated Server Loader 0.20.1. Máy chủ chạy bàn thử Sinh tồn trên bản sao thế giới phẳng. Hai tiến trình nạp JAR tích hợp 2.16.0 có SHA-256 `0d54501ad02ff22955bab6481328f13e29f2e84127d34316bde0df4805236b28` và đều thoát mã 0. JAR phát hành sau đó chỉ thay một lớp để bổ sung kiểm tra quyền đặt khối của chế độ Phiêu lưu. Phép thử bằng JAR phát hành xác nhận quyền này qua Fabric GameTest.

1. Dùng Que Chỉ Huy nhấp trái `(40, −62, 6)` rồi nhấp phải `(51, −61, 15)`. Menu báo vùng chọn chồng lên lãnh thổ `KingdomsQA`. Máy chủ xác nhận khối cỏ tại góc thứ hai vẫn nguyên. [Vùng chồng lấn](native-founding-overlap.png)
2. Chọn lại góc thứ nhất `(180, −62, 6)` và góc thứ hai `(191, −61, 15)`. Máy chủ tự chuẩn bị vùng 12 × 10 block ở Y −62. Trước khi nhấn xác nhận, lệnh đối chiếu trong Minecraft ghi nhận cả 120 vị trí trên mặt phẳng Y −61 đã thành không khí. Tại hố thử, Y −63 là đất và Y −62 là khối cỏ.
3. Mở lại Que Chỉ Huy. Trang thành lập giữ nguyên hai góc, hiện diện tích 120 block vuông và một nút xác nhận. Bấm nút mở thẳng tổng quan `TerrainQA` cấp Ruby. [Xác nhận vùng đã chọn](native-founding-confirm.png) · [Tổng quan sau thành lập](native-founding-overview.png)

Đọc dữ liệu chunk sau khi dừng server xác nhận Y −62 gồm 99 khối đất và 21 khối cỏ, Y −63 gồm 120 khối đất và Y −61 gồm 120 khối không khí trong phạm vi. Khối cỏ đối chiếu tại `(179, −61, 6)` nằm ngoài vùng chọn, trùng với bản sao trước lượt thử.
