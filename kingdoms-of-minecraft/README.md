# Kingdoms of Minecraft

Kingdoms of Minecraft 2.18.0 là mod quản lý vương quốc cho Minecraft Java Edition 26.3 chạy Fabric. Cầm **Que Chỉ Huy** để quản lý lãnh thổ, dân cư, quân đội và kho trong game. Máy chủ kiểm tra quyền quản lý và lưu dữ liệu. JAR chứa cả giao diện, model dân làng và huy hiệu.

- Minecraft Java 26.3 · Java 25 · Fabric Loader từ 0.20.0, khuyến nghị 0.20.1 · Fabric API 0.167.0+26.3
- Cài cùng bản trên client và Dedicated Server. [JAR 2.18.0](releases/kingdoms-of-minecraft-fabric-26.3-2.18.0.jar) · [Cài đặt, build và quản trị](INSTALL.md)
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

1. Mở Que Chỉ Huy và bấm **Chọn hai góc**. Nhấp trái vào block có cao độ nền mong muốn. Nhấp phải góc đối diện trong cùng dimension để chọn hình chữ nhật theo X/Z, tính cả hai góc và các cột trên đường biên.
2. Máy chủ kiểm tra quyền, giới hạn thế giới và vùng chồng lấn rồi tự động san nền. Công trình, cây và chất lỏng phía trên Y của góc đầu đều bị dọn. Máy chủ đặt khối cỏ ở Y đó và lấp đất nơi cần trong bốn lớp ngay bên dưới.
3. Máy chủ chia công việc qua nhiều tick và hiển thị phần trăm tiến độ. Khi người chọn ở cùng chiều không gian và chunk tiếp theo được tải, máy chủ tiếp tục từ vị trí đã lưu. Nút **Xác nhận thành lập vương quốc** được mở khóa khi san xong. Quyền sở hữu vùng đầu tiên áp dụng trên toàn bộ chiều cao. Dùng **Lãnh thổ** để thêm căn cứ, mở rộng, thu hẹp, chọn thủ đô, chuyển nhượng hoặc bỏ vùng. **Bản đồ** thể hiện các vùng và cổng đã biết.

Đường ranh trên bản đồ thể hiện quyền sở hữu. Người chơi đi qua ranh giới, đặt và phá block, mở rương và sử dụng nội thất theo quy tắc Minecraft. Tường và cổng đóng có va chạm vật lý. Các lệnh quản lý qua Que Chỉ Huy vẫn kiểm tra quyền.

## Làng Vanilla và vương quốc tự sinh

Trong chunk mới, Minecraft sinh làng Vanilla theo bộ sinh gốc. Vương quốc NPC rộng 128 × 128 block sinh từ bộ cấu trúc `kingdomsofmc:kingdoms` riêng, với cùng kiến trúc theo vùng. Bộ sinh xét khoảng cách với các ứng viên làng để tránh chồng lấn. Để tìm vương quốc Đồng bằng, dùng `/locate structure kingdomsofmc:kingdom_plains`. [Cấu hình sinh thế giới và các mã cấu trúc](INSTALL.md#sinh-làng-và-vương-quốc)

Chunk đã lưu tiếp tục dùng công trình và dữ liệu hiện có. Wanderer đã xuất hiện vẫn có thể được mời vào vương quốc. Wanderer mới đến từ luồng tuyển mộ.

## Phòng thủ và quyền ra vào

- Để đăng ký tường, mở **Phòng thủ → Thêm tường**, rồi chọn hai đầu một đoạn tường thẳng bằng Que Chỉ Huy. Xác nhận tên đoạn. Các đoạn tường vật lý của thành tự sinh được nhận diện khi chunk liên quan được tải.
- Chọn một lính trong nhóm **Quân đội**, mở **Phòng thủ** và giao chốt. Nhấp phải lên nền để chỉ định vị trí đứng. Với tuần tra bên ngoài, chọn hai điểm. Chỉnh khoảng cách nhận diện trong nhóm này hoặc qua cấu hình server. Mặc định lính phát hiện trong 10 block tính từ tường và có giới hạn truy đuổi 32 block từ chốt.
- Chế tạo **Cánh Cổng Lớn** trong bàn 3 × 3. Hàng trên đặt song sắt giữa hai thỏi sắt. Hàng giữa đặt vật phẩm Cổng Thành giữa hai song sắt. Hàng dưới đặt ba ván gỗ. Khi lắp thủ công, nhấp mặt trên của khối nền giữa khung cổng, quay mặt vuông góc lối đi. Cánh cổng rộng 11 block, thân cánh cao 6 block và cần rãnh nâng trống đến hàng thứ 13. Thành tự sinh mới có sẵn khung này giữa hai tháp canh.
- Trang **Cổng** cho người có quyền mở, đóng hoặc khóa lối đi. Cổng chính, cổng phụ của thành tự sinh và Cánh Cổng Lớn ở chế độ tự động mở ban ngày khi an toàn và đóng ban đêm hoặc khi có báo động. Cánh Cổng Lớn nâng hạ từng hàng. Chọn **Bật điều khiển tự động** để trở lại lịch.
- Có thể chế tạo **Cổng Thành** 7 × 5 block bằng bốn thỏi sắt, ba song sắt và hai ván gỗ, hoặc đăng ký một hàng 3–11 cổng hàng rào bằng cách chọn hai đầu hàng.
- Cổng đóng chắn lối đi bằng va chạm vật lý. Trong mọi lãnh thổ, đối thủ đi vào được có thể giao chiến, mở kho và phá block ngay cả khi chưa tuyên chiến.
- Trong **Quyền ra vào**, chọn người chơi, NPC hoặc quân đoàn đủ điều kiện rồi chọn phạm vi và thời hạn. Cấp Vàng đề xuất, Lục bảo được ủy quyền có thể cấp theo thời hạn, Kim cương được ủy quyền và Ruby có thể cấp lâu dài. Thu hồi tại cùng trang. Lính canh dùng quyền để nhận diện khách và vẫn phản ứng nếu khách tấn công cư dân.
- **Cấp bậc và huy hiệu** quản lý cấp bậc, bổ nhiệm và quyền được giao. Sáu cấp Copper, Silver, Gold, Emerald, Diamond và Ruby vẫn hiện trước ngực người và NPC trên mô hình hỗ trợ.

## Dân cư, nghề và quân đội

1. Cầm Que Chỉ Huy và nhấp phải dân làng chưa thuộc vương quốc. Bấm **Chiêu mộ — 10 ngọc lục bảo**. Khi thành công, dân làng ở nguyên vị trí, giữ UUID và nhận huy hiệu Đồng.
2. Nhấp phải lại để mở **Chọn nghề nghiệp**. Chọn nghề trong danh sách. Lần tương tác sau hiển thị nghề hiện tại, nút đổi nghề và các nhiệm vụ của nghề đó. Dân làng dùng trạm làm việc phù hợp khi có chỗ trống hoặc nhận điểm làm việc được giao.
3. Cư dân mặc trang phục theo nghề. Khi làm việc, họ cầm công cụ và thực hiện động tác tương ứng. Thợ mỏ dùng cuốc, tiều phu vung rìu và thợ săn giương cung.
4. Dùng **Dân số và tuyển mộ → Tuyển mộ** để sử dụng luồng mua dân cư, Wanderer hoặc quân theo lô. Dân làng tự nhận giường trống. Quản lý nhà ở và huấn luyện vẫn có trong các trang tương ứng.

Cư dân được quản lý đi đến trạm trước khi làm việc và về giường hoặc điểm trú khi trời tối. Khi đang được dẫn bằng xích hoặc nhận lệnh di chuyển trực tiếp, cư dân ưu tiên đích đã chỉ định.

Lệnh trong trang **Quân đội** có thể giao cho lính đã chọn hoặc đội quân theo quyền của người chỉ huy. Lệnh giữ chốt và tuần tra được lưu cùng đích. Tuyến tuần tra quanh điểm đã chọn đi qua bốn mốc. Lệnh đi theo hoặc tấn công tiếp tục khi người chỉ huy trở lại và điều kiện của lệnh còn hợp lệ.

Xem vị trí tương ứng cho từng nghề trong hướng dẫn cài đặt. [Điểm làm việc](INSTALL.md#điểm-làm-việc)

### Hộ tống và cấp trang bị

- Trong **Quân đội**, vòng lệnh nhanh hoặc hồ sơ lính, chọn **Hộ tống người chỉ huy**. Lính giữ đội hình, ưu tiên địch đang đe dọa người chỉ huy và trở lại đội hình sau khi giao chiến. Dùng **Dừng hộ tống** cho cả đội hoặc lính đã chọn.
- Tân binh nhận huy hiệu Bạc và bắt đầu với ô trang bị trống. Để cấp trang bị, người có quyền chỉ huy thả vũ khí, giáp hoặc khiên phù hợp gần lính. Khi lính nhận món thay thế, món cũ rơi xuống để nhặt lại.

### Dẫn dân làng và golem bằng Dây Xích

Đặt ba vật phẩm Xích Sắt Vanilla (`minecraft:iron_chain`) vào cùng một cột trên bàn chế tạo để nhận một **Dây Xích** (`kingdomsofmc:chain_rope`). Có thể xếp tối đa 64 dây trong một ô. Cầm dây rồi nhấp phải dân làng trưởng thành hoặc golem thuộc vương quốc mà bạn có quyền quản lý. Dân làng Vanilla ở ngoài vùng bảo vệ cũng có thể được dẫn. Golem tạm dừng nhiệm vụ trong lúc đi theo.

Trong Sinh tồn, mỗi lần nối dùng một dây. Giữ Shift và nhấp phải NPC đang nối với bạn để tháo và nhận lại dây, kể cả khi đang cầm món khác. NPC đi theo bằng đường đi Minecraft. Liên kết được lưu và việc đi theo tạm dừng khi người dẫn rời máy chủ, chết hoặc sang dimension khác. Khi NPC chết, quy tắc rơi vật phẩm của sinh vật quyết định việc thả dây đã dùng.

### Warden Golem

**Warden Golem** (Golem Trấn Giữ) là dạng golem phòng thủ của vương quốc, có mô hình và hoạt ảnh riêng. Iron Golem dựng bằng khung sắt chữ T nhận dạng Warden khi người có quyền đăng ký golem hoặc liên kết với lò rèn. Máy chủ giữ UUID khi chuyển dạng. Các chỉ số chiến đấu, Địa Chấn, Xung Phong, Hộ Vệ và sửa chữa dùng cấu hình `ironGolem`. [Cấu hình máy chủ](INSTALL.md#cấu-hình)

## Ngoại giao và chiếm đóng

- Vào **Ngoại giao** để đề nghị liên minh, chấp nhận từ phía còn lại, tuyên chiến hoặc thương lượng hòa bình.
- Máy chủ xác định đồng minh theo vương quốc và quan hệ ngoại giao hiện tại. Đòn đánh có nguồn từ đồng minh bị chặn. Cung thủ sẽ tìm góc bắn khác nếu đồng minh chắn đường.
- Để chiếm thành NPC, hạ vua. Cận vệ phản ứng bằng AI chiến đấu. Đòn kết liễu hợp lệ chuyển quyền cho người chơi trực tiếp hạ vua hoặc chủ vương quốc của người lính kết liễu. Người chơi chưa sở hữu vương quốc sẽ kế nhiệm và rời vị trí thành viên cũ nếu có. Nếu người thắng đã sở hữu vương quốc, vùng đất và kho được sáp nhập. Trường hợp vượt giới hạn lưu trữ, quyền tiếp quản được giữ cho người thắng và máy chủ tự thử chuyển giao lại.
- Để đánh chiếm vương quốc người chơi, dùng chiến dịch trong **Chiến tranh**. Giữ điểm chỉ huy thực ở thủ đô cùng ít nhất một lính đã huấn luyện. Điểm chỉ huy có thể gắn vào chuông, bục đọc sách hoặc lodestone. Tùy chọn chiến dịch xác định việc nhận cư dân đủ điều kiện hoặc giữ vùng làm căn cứ.
- **Iron Golem** có liên kết lò rèn, yêu cầu sửa chữa và đăng ký cho lãnh thổ. Gia đình và việc sinh dân vẫn dùng giường, thức ăn và điều kiện an toàn. [Điều kiện và phần chưa hỗ trợ](TEST_REPORT.md)

## Kho, công trình và quái vật

- **Resources** cho nộp vật phẩm vào kho vương quốc. Lúa mì, thân gỗ sồi, đá cuội, thỏi sắt, thỏi vàng và ngọc lục bảo lần lượt bổ sung lương thực, gỗ, đá, sắt, vàng và ngân khố.
- Rương tự sinh có bảng vật phẩm theo khu. Nhà dân và nhà nghề nghiệp dùng các bảng riêng. Tầng hầm và doanh trại có thêm trang bị phù phép, còn kho hoàng gia có phần thưởng quý nhất. Máy chủ điều chỉnh tỷ lệ, số lượng đồ quý và tỷ lệ phù phép tối đa trong `naturalKingdomLoot`. [Cấu hình máy chủ](INSTALL.md#cấu-hình)
- **Xây dựng** mở thẳng thư viện 42 mẫu gốc với ảnh xem trước, kích thước và nguyên liệu. Chọn một mẫu rồi dùng Que Chỉ Huy nhấp block dưới lối vào. Bảng xác nhận mở lại để xoay 90° hoặc bắt đầu xây. Mô hình xanh cho phép xác nhận. Mô hình đỏ hiển thị lý do. Có thể đổi bảng vật liệu theo vùng ngay trong thư viện.
- Nộp vật phẩm từ túi vào kho riêng của công trình. Thợ xây đủ điều kiện đến công trường và dùng dần vật liệu đã nộp. Quản lý tiến độ, số thợ, ưu tiên, tạm dừng, hủy và sửa chữa trong cùng mục. Sau khi hủy, dùng **Nhận nguyên liệu chưa dùng** để lấy phần chưa sử dụng. Rương đặt từ bản thiết kế được để rỗng. Mẫu khung cổng dùng bộ cổng hiện có để lắp phần cơ khí.
- **Buildings** có nhà nhỏ và tháp canh. Chọn nền phẳng 5 × 5 trong lãnh thổ và đứng ở góc tây bắc, ở cao độ block xây đầu tiên. Nhà cần 56 gỗ và 15 đá, tháp cần 39 gỗ và 16 đá. Thợ xây cần nền hợp lệ, không gian trống và chunk đang tải. Công việc thu hoạch có thể dùng **Mark farm here** cho ruộng lúa mì đã trồng.
- Khi bật sinh làng trung cổ, thành mới rộng mặc định 128 × 128 block. Lâu đài có cổng vòm nhô ra, bốn tháp mái tối và tường răng cưa. Hai tầng nổi và kho báu tầng hầm nối bằng cầu thang. Đội hình mặc định có 80 lính và 8 golem vương quốc, gồm 20 lính nội thành và 20 lính tuần tra trên bốn mặt tường. Thành đã lưu giữ quy mô cũ.
- Cư dân làm việc ban ngày và về ngủ trên giường được phân vào ban đêm. Khi thiếu giường, mục Dân cư của Que Chỉ Huy hiển thị số cư dân đang được tải cần chỗ ngủ. Dân thường tìm chỗ trú khi có báo động. Các nhiệm vụ dân sự đã giao tiếp tục vào giờ làm việc.
- Khu dân cư của thành mới có nhà mái bằng viền gỗ đỏ, nhà gỗ mái chữ A và nhà khung gỗ mái đồng xanh. Các lô nằm trong nội thành và lối vào nối với phố chính. Mỗi nhà có hai tầng sinh hoạt, cầu thang trong nhà và tầng hầm riêng với hai rương loot. Các nghề hiện có có công trình và khu làm việc nhận biết được qua hình dáng và vật dụng trưng bày. [Ảnh và báo cáo kiểm thử](TEST_REPORT.md)
- Zombie và Skeleton dùng trang bị và chỉ số Vanilla. Zombie xuất hiện ban đêm và chết dưới nắng trực tiếp. Zombie thường có thể phối hợp theo nhóm. Điều chỉnh quy mô nhóm Zombie sinh tự nhiên bằng `zombie.nightSpawnMultiplier` trong cấu hình máy chủ. [Các tùy chọn máy chủ](INSTALL.md#cấu-hình)
- Người quản trị có thể khảo sát, đặt khu định cư và nâng cấp làng cũ với bộ lệnh riêng. [Danh sách lệnh quản trị](INSTALL.md#quản-trị-khu-định-cư)

## English overview

Kingdoms of Minecraft 2.18.0 runs on Fabric for Minecraft Java 26.3. The first corner selected with the Command Stick sets the founding ground height. Selecting the second corner starts clearing all blocks and fluids above that height in the selected area. Confirm founding after leveling completes. Install the same mod JAR and Fabric API on both client and server. [Installation and administration](INSTALL.md) · [Test coverage](TEST_REPORT.md)
