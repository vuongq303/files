# Kiểm thử thợ xây trong Minecraft Sinh tồn

Phiên trực quan dùng Minecraft Java 26.3, JDK 25, Fabric Loader 0.20.0 phía Client, 0.20.1 phía Dedicated Server và Fabric API 0.167.0+26.3. Client tiếng Việt chạy chế độ Sinh tồn trong một bản sao thế giới trên loopback. Bộ kiểm thử chuẩn bị thợ, nguyên liệu và vật cản, gọi thao tác dùng Que Chỉ Huy khi người thử đang cầm đúng vật phẩm và xác định khối người thử chọn. Việc chọn mẫu, xem trước, báo giá và xác nhận diễn ra trong menu thật. Máy chủ tự điều động và chạy AI thi công.

## Công cụ, hướng nhìn và âm thanh

Máy chủ và máy khách cùng dùng JAR tích hợp có SHA-256 `28d49107aef46e803d2758ae607e2e6af5d13534269cb9c67d37190c3a23069d`. Xưởng làm cung tên bắt đầu với một thợ ở cách công trường 18 block và bốn loại vật cản.

| Thao tác đã quan sát | Vật phẩm hiển thị ở tay phải | Khoảng cách từ mắt đến tâm khối |
|---|---|---:|
| Cắt lá sồi | Kéo | 2,64 block |
| Phá đá | Cúp sắt | 2,45 block |
| Đào đất | Xẻng sắt | 3,00 block |
| Chặt thân bạch dương | Rìu sắt | 2,52 block |
| Đặt đá cuội | Khối đá cuội | 2,27 block |

Trong cả năm mẫu, máy chủ ghi nhận vung tay tại tick thay đổi khối và ô tay chính của NPC vẫn rỗng. Góc lệch lớn nhất giữa hướng mắt và tâm khối là 3,61°. Khi chặt gỗ, người chơi ở cách thợ 2,03 block và nằm lệch 36,60° so với hướng thợ đang nhìn. Bộ nghe phía Client nhận đủ năm âm thanh phá hoặc đặt ở đúng tọa độ. Các ảnh chụp được lấy khi tạm dừng game tại khung hình sau thao tác. [Cắt lá](cat-la.webp) · [Đào đá](dao-da.webp) · [Đào đất](dao-dat.webp) · [Chặt gỗ](chat-go.webp) · [Đặt đá cuội](dat-khoi.webp)

Sau năm mẫu, Minecraft chạy một đợt `tick sprint` để tiếp tục xưởng. Tới bước 131/138, đã ghi 136 lần thay đổi khối đồng bộ với nhịp đánh. Tầm lớn nhất vẫn là 3,00 block từ mắt đến tâm khối. Góc lệch lớn nhất là 9,53°. Trong 26 quan sát có người chơi đứng cách dưới 5 block, thợ giữ hướng về khối. Dữ liệu lưu của công trình có bảy vị trí giàn giáo tạm đã được lắp thật.

## Khởi động lại khi đang dùng giàn giáo tre

Cùng bản lưu xưởng được mở lại trên JAR tích hợp có SHA-256 `13087203b6b2438d40fa11ea435249fcd968beb094a565932d73306e240e4586`. Trước khi cho máy chủ chạy tick tiếp, đã đối chiếu cùng mã công trình, thợ được giao, bước 131/138, vật liệu đã giữ riêng và đủ bảy tọa độ giàn giáo. Công trình tự tiếp tục mà không cần xác nhận hoặc thu thêm vật liệu.

Sau khi mở tick, thợ lắp thêm giàn tại `(26, -58, -30)`, lên cao 3 block so với mặt đất và đặt phiến sồi ở `(27, -55, -30)` từ khoảng cách 1,33 block. Client hiển thị thợ đứng trên các khối giàn trong thế giới. [Thợ xây trên giàn giáo tre](tho-tren-gian-giao.webp)

Ở lần mở lại tiếp theo trên JAR có SHA-256 `67395cdb72e7a98f112b97030ce5dea17644d91b1afbad8c1698027906969b85`, xưởng khôi phục đúng bước 133/138, cùng thợ, vật liệu giữ riêng và 12 vị trí giàn tre. Thợ đang ở Y = −56 đã hạ xuống để đặt rương, bàn làm cung, kệ và đèn. Công trình đạt 138/138 bước và đúng loại khối tại 134/134 vị trí. Thợ còn đủ 20 máu sau khi dọn giàn. Cả 12 khối giàn tạm đã được thu dọn, bộ kiểm thử ghi nhận 0 vật phẩm giàn hoặc tre rơi, và số lượng từng vật phẩm trong kho chung khớp trước và sau lượt hoàn thiện. Khối kính đối chứng ngoài công trình còn nguyên. Đợt hoàn thiện dùng lệnh `tick sprint` của Minecraft. [Xưởng sau khi hoàn thành và dọn giàn](xuong-hoan-thanh.webp)

## Tháp canh

Đã chọn mẫu trong menu tiếng Việt và xác nhận tại lối vào `(16, -60, 37)`, hướng 0°. Mẫu có 2.365 vị trí và cao 24 block tính từ gốc. [Xác nhận công trình trong Minecraft](chon-thap-canh.webp)

Các bản tích hợp trước dừng ở bước 309 và 349 khi đường đến sàn cao bị kẹt. Giữ nguyên tiến độ và vật liệu, sau đó dùng cùng JAR SHA-256 `67395cdb72e7a98f112b97030ce5dea17644d91b1afbad8c1698027906969b85` để mở lại đúng tháp đang ở bước 349. Thợ tự lắp giàn đầu ở `(20, -59, 43)` và leo từ Y = −59 lên Y = −57,75 qua sáu tick liên tiếp. Một khối giàn Vanilla đối chứng, 13 giàn Vanilla và 17 tre trong kho đều giữ nguyên tại mốc lấy mẫu. [Thợ xây lên sàn tháp](tho-len-san-thap.webp)

Sau khi leo, thợ tiếp tục thêm 67 khối đúng mẫu và đạt **416/2.365**. Công trình sau đó tạm dừng với lý do thiếu lối tiếp cận tới vị trí `(10, -57, 45)`. Hai khối giàn tre vẫn thuộc công trình và bộ kiểm thử ghi nhận 0 vật phẩm giàn hoặc tre rơi. Lượt tháp này xác nhận phục hồi công trình cũ, lắp và leo giàn thật. Việc hoàn thành toàn bộ và dọn giàn ở tháp vẫn chưa được xác nhận. Quá trình dài dùng `tick sprint`, nên đây là kiểm thử chức năng.

## Xác nhận trên JAR bàn giao

JAR có SHA-256 `b2e7001f618ceac10d2fb35674994607f66151bc50f8715a474cb5362555ea33` lặp lại thành công ca xưởng. Máy chủ khôi phục bước 133/138 cùng thợ, vật liệu đã giữ riêng và đủ 12 vị trí giàn thực tế. Thợ hạ xuống rồi hoàn thành 138/138, đối chiếu đúng loại khối tại 134/134 vị trí. Sau khi dọn giàn, vật liệu dành riêng đã dùng hết, thợ vẫn có 20 máu và khối kính ngoài công trường còn nguyên. Bộ kiểm thử ghi nhận 0 khối giàn tạm và 0 vật phẩm giàn hoặc tre rơi trong khu vực. Đối chiếu từng nhóm vật phẩm cho thấy kho chung giữ nguyên. Năm bước cuối được chạy với `tick sprint`. [Xưởng trong JAR bàn giao](xuong-ban-giao.webp)

Khi mở lại tháp canh bằng JAR bàn giao, máy chủ giữ đúng **416/2.365** bước và hai khối giàn đã lưu. Sau 7.000 tick tăng tốc, công trình vẫn chờ thợ và chưa tăng tiến độ, dù thực thể thợ xây đã được tải trong khu vực. Giàn Vanilla đối chứng và kho vẫn giữ đủ 13 giàn Vanilla, 17 tre. Không ghi nhận vật phẩm tre hoặc giàn rơi trong khu vực. Kết quả này chưa xác nhận thi công trọn vẹn tháp canh sau khi mở lại.
