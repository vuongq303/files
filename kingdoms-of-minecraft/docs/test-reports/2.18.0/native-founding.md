# San nền và thành lập vương quốc trong Minecraft Fabric 2.18.0

Minecraft Java 26.3 dùng Temurin 25 và Fabric API 0.167.0+26.3. Client đồ họa Fabric Loader 0.20.0 kết nối localhost với Dedicated Server Loader 0.20.1. Cả hai nạp đúng JAR có SHA-256 `df974903318be2371e0e71ba5f8b0da15a7485237d6474d1b57926aa3fea7f6c`. Các phép thử chạy trên bản sao của Overworld seed 42. Chọn góc và xác nhận bằng Que Chỉ Huy trong Sinh tồn. Console chỉ dựng vật đối chứng, đặt góc máy và đọc trạng thái Minecraft. [Nhật ký và kiểm tra block](native-founding-evidence.txt)

## Góc thứ nhất thấp hơn

Nhấp trái `(32, 64, −96)` rồi nhấp phải `(127, 76, −33)`. Hai góc tạo vùng 96 × 64 trên 24 chunk. Menu ghi cùng hai tọa độ và tiến độ tăng từ 12% đến 28% trong các khung hình lấy mẫu. Nút xác nhận bị khóa khi san nền đang chạy. [Tiến độ trong Client](native-founding-progress.png)

- Đọc toàn bộ 24 chunk đã lưu trước khi xác nhận. Cả 6.144 ô ở Y64 đều là `grass_block`. Tất cả block phía trên Y64 trong hình chữ nhật đều là không khí. Mặt bằng cắt qua rừng sồi sẫm và sườn dốc tự nhiên, với mẫu mặt đất ban đầu từ Y62 đến Y79.
- Vùng thử có một thân cây tự sinh, công trình ván gỗ, rương chứa một viên kim cương, một khối gỗ đặt qua Client và hai bể nước, dung nham làm đối chứng. Máy chủ xác nhận tất cả đã biến mất phía trên mặt nền. Vùng đã dọn vật phẩm do khâu chuẩn bị làm rơi trước khi bắt đầu. Sau san nền không có thực thể vật phẩm trong vùng kiểm tra.
- Hố kiểm tra sâu chứa đúng bốn lớp `dirt` ở Y60–63. Y59 vẫn là không khí và khối lục bảo ở Y58 còn nguyên. Nước đối chứng tại Y61 và nước tự nhiên ở ba mẫu Y62 chuyển thành `dirt`, trong khi khối andesite chắc ở cùng độ cao giữ nguyên. Bốn khối mốc đặt sát bốn cạnh bên ngoài đều còn nguyên. Đối chiếu nguồn với bản lưu mới cũng xác nhận 82 ô không khí trong ba cột hang tự nhiên ở các dải Y9–36, Y−5–21 và Y9–35 giữ nguyên.

## Mở lại và xác nhận

Sau khi mặt bằng hoàn tất, đặt một khối len xanh ở `(100, 71, −70)` trên chính vùng đã san rồi lưu và dừng máy chủ. Mở lại Client và Dedicated bằng cùng JAR. Que Chỉ Huy khôi phục hai góc và hiển thị đúng một nút **Confirm founding the kingdom** ở trạng thái khả dụng. Bấm nút mở tổng quan `TerrainQA · Ruby` với một lãnh thổ. Tệp `territory.dat` lưu thủ đô trong Overworld đúng X32–127 và Z−96–−33. Khối len xanh còn nguyên sau khi nạp lại, xác nhận và lưu. Đọc lại đủ 24 chunk thấy đây là block duy nhất phía trên Y64 trong vùng. Hai lượt Client và Dedicated đều thoát mã 0. [Hộp xác nhận sau khi mở lại](native-founding-reopened.png) · [Tổng quan sau khi thành lập](native-founding-overview.png)

## Góc thứ nhất cao hơn

Trên bản sao riêng của cùng thế giới, nhấp trái `(−80, 74, −96)` rồi nhấp phải vào mặt bên của block `(−49, 68, −65)`. Vùng 32 × 32 đi qua bốn chunk và một đoạn sông tự nhiên. Địa hình lấy mẫu từ Y59 đến Y69. Sau khi san, cả 1.024 ô ở Y74 đều là `grass_block` và các ô cao hơn đều là không khí. Cột `(−78, −94)` giữ nước tự nhiên tại Y62 và có đúng bốn lớp `dirt` từ Y70 đến Y73 ngay dưới nền. Menu hiển thị hai góc đã chọn và một nút xác nhận khả dụng. Client và Dedicated đều thoát mã 0. [Góc cao được chọn trước](native-founding-higher.png)

Mã băm `level.dat` và hai tệp vùng block của bản nguồn khớp trước và sau các lượt thử. [Đối chiếu dữ liệu](native-founding-evidence.txt)
