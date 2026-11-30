# Kingdoms of Minecraft

Kingdoms of Minecraft 2.11.0 là mod quản lý vương quốc cho Minecraft Java Edition 26.3 chạy Fabric. Cầm **Que Chỉ Huy** để quản lý lãnh thổ, dân cư, quân đội và kho trong game. Máy chủ kiểm tra quyền và lưu dữ liệu. JAR chứa cả giao diện, model dân làng và huy hiệu.

- Minecraft Java 26.3 · Java 25 · Fabric Loader từ 0.20.0, khuyến nghị 0.20.1 · Fabric API 0.167.0+26.3
- Cài cùng bản trên client và Dedicated Server. [JAR 2.11.0](releases/kingdoms-of-minecraft-fabric-26.3-2.11.0.jar) · [Cài đặt, build và quản trị](INSTALL.md)
- [Nhật ký thay đổi](CHANGELOG.md) · [Báo cáo build](BUILD_REPORT.md) · [Báo cáo kiểm thử](TEST_REPORT.md) · [Hiệu năng](PERFORMANCE_REPORT.md) · [Báo cáo chuyển đổi dữ liệu](MIGRATION_REPORT.md)
- [JAR 2.4.0 cho thế giới chưa nâng cấp](releases/kingdoms-of-minecraft-fabric-26.3-2.4.0.jar)

## Que Chỉ Huy

Vào thế giới lần đầu với bản này để nhận một que. Có thể chế tạo thêm bằng một gậy và một ngọc lục bảo, đặt ở bất kỳ hai ô nào trong bàn chế tạo. Que có tên màu vàng và hiệu ứng ánh tím. Que được giữ khi chết và hồi sinh, kể cả khi tùy chọn giữ đồ đang tắt. Phím thả đồ và thao tác kéo que ra ngoài túi đồ đều bị chặn. Quyền vẫn do UUID, cấp bậc và nhiệm vụ của nhân vật trên máy chủ xác định.

| Thao tác khi cầm que | Kết quả |
|---|---|
| Nhấp phải vào không khí | Mở bảng điều khiển. |
| Nhấp phải dân làng, Wanderer, quân lính, vua hoặc Golem | Mở thông tin và các thao tác theo đối tượng. |
| Giữ Shift và nhấp phải | Mở vòng lệnh quân sự nhanh. |
| Nhấp trái rồi nhấp phải block trong chế độ chọn vùng | Đặt hai góc, không phá block ở góc thứ nhất. |
| Nhấp phải block hoặc thực thể sau khi chọn nhiệm vụ | Gửi đích của nhiệm vụ tương ứng. |
| Nhấn Escape trong lúc chọn góc hoặc đích | Hủy chế độ chọn hiện tại. |

Bảng điều khiển chia thành chín nhóm vương quốc, lãnh thổ, dân số và tuyển mộ, quân đội, xây dựng, tài nguyên, phòng thủ và quyền ra vào, ngoại giao và chiến tranh, cài đặt. Mỗi nhóm có trang con, nút quay lại, tìm kiếm, lọc và phân trang. Nút bị khóa hiện lý do. Dùng **Options → Language** của Minecraft để đổi ngôn ngữ, và dùng **Settings** của Que để bật hoặc tắt đường ranh hiển thị.

## Thành lập và quản lý lãnh thổ

1. Mở **Founding → Choose two corners**. Nhấp trái một block làm góc thứ nhất, nhấp phải góc đối diện trong cùng dimension. Nhấp lại góc thứ nhất để chọn lại.
2. Bảng **Selected area** ghi hai tọa độ, chiều rộng, chiều dài và diện tích. Mốc đang chọn màu vàng, vùng hợp lệ màu xanh lá và vùng xung đột màu đỏ. Khi ở trong lãnh thổ của mình, có thể thấy đường biên màu xanh dương.
3. Chọn tên, màu, biểu tượng và độ cao bảo vệ. Mặc định hình chữ nhật theo X/Z bảo vệ toàn bộ độ cao xây dựng. Có thể chọn giới hạn giữa hai cao độ của hai góc. Kiểm tra rồi xác nhận. Máy chủ kiểm tra lại chồng lấn và giới hạn.
4. Dùng **Territory** để thêm căn cứ, mở rộng, thu hẹp, chọn thủ đô, chuyển nhượng hoặc bỏ vùng. Các chunk từ bản cũ vẫn dùng quy tắc cũ. **Map** thể hiện vùng và cổng đã biết theo dimension. Cuộn để thu phóng, kéo để di chuyển và bấm vùng để xem tọa độ.

Đường ranh trên bản đồ chỉ thể hiện quyền sở hữu. Qua ranh giới, bay, đào trong nền đá hoặc đất sâu và dịch chuyển dùng địa hình thực và quy tắc Minecraft. Tường và cổng đóng có va chạm vật lý. Máy chủ vẫn kiểm tra quyền khi tác động tài sản, kho và cư dân.

## Phòng thủ và quyền ra vào

- Để đăng ký tường, mở **Phòng thủ → Thêm tường**, rồi chọn hai đầu một đoạn tường thẳng bằng Que Chỉ Huy. Xác nhận tên đoạn. Các đoạn tường vật lý của thành tự sinh được nhận diện khi chunk liên quan được tải.
- Chọn một lính trong nhóm **Quân đội**, mở **Phòng thủ** và giao chốt. Nhấp phải lên nền để chỉ định vị trí đứng. Với tuần tra bên ngoài, chọn hai điểm. Chỉnh khoảng cách nhận diện trong nhóm này hoặc qua cấu hình server. Mặc định lính phát hiện trong 10 block tính từ tường và có giới hạn truy đuổi 32 block từ chốt.
- Chế tạo **Cánh Cổng Lớn** trong bàn 3 × 3. Hàng trên đặt song sắt giữa hai thỏi sắt. Hàng giữa đặt vật phẩm Cổng Thành giữa hai song sắt. Hàng dưới đặt ba ván gỗ. Khi lắp thủ công, nhấp mặt trên của khối nền giữa khung cổng, quay mặt vuông góc lối đi. Cánh cổng rộng 11 block, thân cánh cao 6 block và cần rãnh nâng trống đến hàng thứ 13. Thành tự sinh mới có sẵn khung này giữa hai tháp canh.
- Trang **Cổng** của Que Chỉ Huy hiển thị thanh HP chung và có các nút mở, đóng, sửa bằng thỏi sắt. Ở chế độ tự động, Cánh Cổng Lớn nâng lên ban ngày khi an toàn, hạ xuống ban đêm hoặc khi có tấn công. Người có quyền có thể điều khiển thủ công và chọn **Bật điều khiển tự động** để quay lại lịch. Khi cổng hết HP, cần một vật phẩm cùng loại để dựng lại tại vị trí cũ.
- Có thể chế tạo **Cổng Thành** 7 × 5 block bằng bốn thỏi sắt, ba song sắt và hai ván gỗ, hoặc đăng ký một hàng 3–11 cổng hàng rào bằng cách chọn hai đầu hàng.
- Khi giao chiến, đội tấn công phải phá cổng để gây hại cho dân cư và tài sản trong vùng cổng bảo vệ. Cơ chế chiếm cổng vẫn có thể mở lối đi tạm thời. Dựng lại cổng khôi phục lớp bảo vệ cho vùng đó.
- Trong **Quyền ra vào**, chọn người chơi, NPC hoặc quân đoàn đủ điều kiện rồi chọn phạm vi và thời hạn. Cấp Vàng đề xuất, Lục bảo được ủy quyền có thể cấp theo thời hạn, Kim cương được ủy quyền và Ruby có thể cấp lâu dài. Thu hồi tại cùng trang. Lính canh dùng quyền để nhận diện khách và vẫn phản ứng nếu khách tấn công cư dân.
- **Cấp bậc và huy hiệu** quản lý cấp bậc, bổ nhiệm và quyền được giao. Sáu cấp Copper, Silver, Gold, Emerald, Diamond và Ruby vẫn hiện trước ngực người và NPC trên mô hình hỗ trợ.

## Dân cư, nghề và quân đội

1. Mở **Dân số và tuyển mộ → Tuyển mộ**, chọn loại người. Có thể nhấp phải trực tiếp vào Wanderer hoặc dân cư đủ điều kiện để chọn NPC đã có trong thế giới.
2. Nhấp phải lên điểm tiếp nhận phù hợp. Dân thường dùng cổng đã đăng ký hoặc giường khu dân cư. Nghề có điểm làm việc cần chọn block tương ứng. Quân đội dùng chuông doanh trại trong lãnh thổ, có hai giường và thùng quân khí ở gần.
3. Xem số người sẵn sàng, giá, lượng Emerald hiện có và chi phí huấn luyện. Chọn số lượng, mở ô thanh toán Emerald hoặc xác nhận lấy Emerald từ túi đồ. Hủy giao dịch trả phần Emerald trong ô. Lính cần thêm lương thực và sắt từ kho.
4. NPC đã tuyển giữ UUID. Chọn **Điểm làm việc** để đổi nghề đã có, **Quân đội** để chỉ huy, hoặc yêu cầu giải ngũ và chọn thùng quân khí. Công dân trưởng thành có thể huấn luyện từ hồ sơ của mình.

Xem vị trí tương ứng cho từng nghề trong hướng dẫn cài đặt. [Điểm làm việc](INSTALL.md#điểm-làm-việc)

## Ngoại giao và chiếm đóng

- Vào **Ngoại giao** để đề nghị liên minh, chấp nhận từ phía còn lại, tuyên chiến hoặc thương lượng hòa bình.
- Máy chủ xác định đồng minh theo vương quốc và quan hệ ngoại giao hiện tại. Đòn đánh có nguồn từ đồng minh bị chặn. Cung thủ sẽ tìm góc bắn khác nếu đồng minh chắn đường.
- Với thành NPC, hạ vua và lực lượng bảo vệ ngai, rồi chọn đúng địch thủ trong **Chiến tranh** và giữ ngai qua thời gian quy định. Với vương quốc người chơi, giữ điểm chỉ huy thực ở thủ đô cùng ít nhất một lính đã huấn luyện. Điểm chỉ huy có thể gắn vào chuông, bục đọc sách hoặc lodestone.
- Lượt chiếm giữ thành công có thể nhận một số dân thường đủ điều kiện hoặc chỉ nhận vùng làm căn cứ. Vùng đất và kho được chuyển một lần. Lính bại trận được giải ngũ trước khi có thể tiếp nhận riêng.
- **Iron Golem** có liên kết lò rèn, yêu cầu sửa chữa và đăng ký cho lãnh thổ. Gia đình và việc sinh dân vẫn dùng giường, thức ăn và điều kiện an toàn. [Điều kiện và phần chưa hỗ trợ](TEST_REPORT.md)

## Kho, công trình và quái vật

- **Resources** cho nộp vật phẩm vào kho vương quốc. Lúa mì, thân gỗ sồi, đá cuội, thỏi sắt, thỏi vàng và ngọc lục bảo lần lượt bổ sung lương thực, gỗ, đá, sắt, vàng và ngân khố.
- **Xây dựng** có thư viện 42 mẫu gốc và bảy bảng vật liệu theo vùng. Mở chi tiết mẫu để xem ảnh, kích thước, sức chứa và hóa đơn. Chọn vị trí rồi dùng Que Chỉ Huy vào block dưới lối vào. Mở lại que khi ngắm vào không khí để xoay hoặc xác nhận. Mô hình xanh cho phép xác nhận. Mô hình đỏ đi kèm lý do cần xử lý.
- Nộp vật phẩm từ túi vào kho riêng của công trình. Thợ xây đủ điều kiện đến công trường và dùng dần vật liệu đã nộp. Quản lý tiến độ, số thợ, ưu tiên, tạm dừng, hủy và sửa chữa trong cùng mục. Sau khi hủy, dùng **Nhận nguyên liệu chưa dùng** để lấy phần chưa sử dụng. Rương đặt từ bản thiết kế được để rỗng. Mẫu khung cổng dùng bộ cổng hiện có để lắp phần cơ khí.
- **Buildings** có nhà nhỏ và tháp canh. Chọn nền phẳng 5 × 5 trong lãnh thổ và đứng ở góc tây bắc, ở cao độ block xây đầu tiên. Nhà cần 56 gỗ và 15 đá, tháp cần 39 gỗ và 16 đá. Thợ xây cần nền hợp lệ, không gian trống và chunk đang tải. Công việc thu hoạch có thể dùng **Mark farm here** cho ruộng lúa mì đã trồng.
- Khi bật sinh làng trung cổ, thành mới rộng mặc định 128 × 128 block. Lâu đài có cổng vòm nhô ra, bốn tháp mái tối và tường răng cưa. Hai tầng nổi và kho báu tầng hầm nối bằng cầu thang. Đội hình mặc định có 80 lính và 8 Iron Golem, gồm 20 lính nội thành và 20 lính tuần tra trên bốn mặt tường. Thành đã lưu giữ quy mô cũ.
- Cư dân làm việc ban ngày và về ngủ trên giường được phân vào ban đêm. Khi thiếu giường, mục Dân cư của Que Chỉ Huy hiển thị số cư dân đang được tải cần chỗ ngủ. Dân thường tìm chỗ trú khi có báo động. Các nhiệm vụ dân sự đã giao tiếp tục vào giờ làm việc.
- Khu dân cư của thành mới có nhà mái bằng viền gỗ đỏ, nhà gỗ mái chữ A và nhà khung gỗ mái đồng xanh. Các lô nằm trong nội thành và lối vào nối với phố chính. Mỗi nhà có hai tầng sinh hoạt, cầu thang trong nhà và tầng hầm riêng với hai rương loot. Các nghề hiện có có công trình và khu làm việc nhận biết được qua hình dáng và vật dụng trưng bày. [Ảnh và báo cáo kiểm thử](TEST_REPORT.md)
- Zombie và Skeleton dùng trang bị và chỉ số Vanilla. Zombie xuất hiện ban đêm và chết dưới nắng trực tiếp. Zombie thường có thể phối hợp theo nhóm và tấn công cổng. Điều chỉnh quy mô nhóm Zombie sinh tự nhiên bằng `zombie.nightSpawnMultiplier` trong cấu hình máy chủ. [Các tùy chọn máy chủ](INSTALL.md#cấu-hình)
- Người quản trị có thể khảo sát, đặt khu định cư và nâng cấp làng cũ với bộ lệnh riêng. [Danh sách lệnh quản trị](INSTALL.md#quản-trị-khu-định-cư)

## English overview

Kingdoms of Minecraft 2.11.0 runs on Fabric for Minecraft Java 26.3. Use the Command Stick to manage server-authorized territories, residents, troops, gates, visitor permits, and badges. Install the same mod JAR and Fabric API on both client and server. [Installation and administration](INSTALL.md) · [Test coverage](TEST_REPORT.md)
