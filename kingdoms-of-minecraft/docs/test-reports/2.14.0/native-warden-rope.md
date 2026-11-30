# Kiểm thử Warden Golem và Dây Xích trong Minecraft

Minecraft Java 26.3 chạy trên JDK 25 và Fabric API 0.167.0+26.3. Dedicated Server dùng Fabric Loader 0.20.1. Client đồ họa dùng Loader 0.20.0 và OpenGL qua llvmpipe. Server và client cùng chạy bản thử 2.14.0 SHA-256 `f7e4ff8965de7079598acaa6c377faeb9d6b470747bd33be03c99041e9215487` ở lượt đầu. Sau khi lưu, cả hai mở lại cùng thế giới bằng JAR bàn giao SHA-256 `fa7cf0a9956d6e2c42278cccff52bb4161401ea329e29a1571b8c15ae3f4b02e`. Cả hai tiến trình ở mỗi lượt lưu và thoát với mã 0.

Thế giới thử là một bản sao của save seed 42 đã chạy trên 2.13.0. Lệnh console dựng bệ kiểm thử, đặt các block mốc và đọc dữ liệu. Thao tác chế tạo, đặt bí ngô, nối và tháo dây đều dùng chuột và bàn phím của Minecraft Client thật. Ba tệp gốc dùng để đối chiếu giữ nguyên mã băm trước và sau lượt thử.

## Warden Golem

- Golem của vương quốc có UUID `9d17b551-490c-379c-9e56-fb40e0bdf9e3` trong save 2.13.0. Cùng UUID hiển thị tên Warden Golem và model Runestone trong cả hai lượt 2.14.0. Lượt cuối ghi nhận 300 máu hiện tại, 300 máu tối đa và 20 giáp trước khi thử nhận sát thương. [Ảnh trên bản bàn giao](native-warden.png)
- Hai khung hình từ client trên bản bàn giao, cùng vị trí Golem `(495.5, 77, -711.5)` và cùng góc máy, cho thấy hai tư thế tay khi đứng yên. Server ghi nhận hai lần trúng 3 sát thương, với máu từ 300 xuống 294. Lượt chụp đứng yên giữ AI tạm thời trên bản sao và bật lại trước khi lưu. Các phép thử kỹ năng, rút lui và chết có trong bộ GameTest. [Khung hình đứng yên thứ hai](native-warden-idle-second.png) · [Kết quả GameTest](packaged-gametest.xml)
- Golem làng Vanilla có UUID `e7d6ae0f-533a-4b4b-a510-08b44ba79353` từng có 300 máu tối đa và 20 giáp trong save 2.13.0. Trên bản thử 2.14.0, cùng UUID hiển thị Iron Golem, có 100 máu tối đa và 0 giáp.
- Trên bản thử 2.14.0, người chơi Survival tự đặt bí ngô khắc lên khung chữ T. Golem sinh qua cơ chế Minecraft, có `PlayerCreated=1`, 100 máu tối đa và 0 giáp. Sau khi mở lại bằng JAR bàn giao, cùng Golem vẫn hiển thị model Vanilla trên bệ thử. [Ảnh Golem Vanilla](native-vanilla-iron-golem.png)

## Chế tạo, nối dây và mở lại thế giới

- Bàn chế tạo Survival cho hai Dây Xích từ sáu xích Vanilla trong lượt đầu. Trên JAR bàn giao, đặt `minecraft:iron_chain` vào ba ô cùng cột cho đúng một `kingdomsofmc:chain_rope`. [Ảnh công thức trên bản bàn giao](native-chain-rope-recipe.png)
- Lượt đầu nối hai dân làng cùng lúc. Mỗi dân làng giữ một Dây Xích theo UUID của cùng người chơi. Hai dân làng di chuyển khoảng 10–12 block theo người chơi; kho đồ của người chơi khi đó trống. Sau khi dừng và mở lại bằng JAR bàn giao, hai UUID và dữ liệu nối dây vẫn được giữ. Cả hai dây được ghi nhận đồng thời trên client. Ảnh đặt hai dân làng cách nhau trong bản sao để phân biệt từng đường dây. [Ảnh hai dây sau khi mở lại](native-two-ropes.png)
- Trên JAR bàn giao, giữ một que gỗ thường và cúi người bấm chuột phải gỡ riêng dây thứ nhất. Số Dây Xích trong kho đồ tăng từ 1 lên 2. Bấm lại cùng mục tiêu vẫn giữ số lượng 2. Gỡ mục tiêu thứ hai tăng lên 3 và xóa cả hai liên kết. Nối và gỡ lại một lần trên cùng JAR cho kết quả 3 → 2 → 3.

Nhật ký nguyên bản nằm trong fixture `/tmp/kingdom-golem-rope-native.Z0mWzt/` với tên `first-server.log`, `first-client.log`, `final-server.log` và `final-client.log`.
