# Kingdoms of Minecraft

Kingdoms of Minecraft 2.27.0 là mod quản lý vương quốc cho Minecraft Java Edition 26.3 chạy Fabric. Cầm **Que Chỉ Huy** để quản lý lãnh thổ, dân cư, quân đội và kho trong game. Máy chủ kiểm tra quyền quản lý và lưu dữ liệu. JAR chứa cả giao diện, model dân làng và huy hiệu.

- Minecraft Java 26.3 · Java 25 · Fabric Loader từ 0.20.0, khuyến nghị 0.20.1 · Fabric API 0.167.0+26.3
- Cài cùng bản trên client và Dedicated Server. [JAR 2.27.0](releases/kingdoms-of-minecraft-fabric-26.3-2.27.0.jar) · [Cài đặt, build và quản trị](INSTALL.md)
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

Bảng điều khiển có các nhóm vương quốc, lãnh thổ, dân số và tuyển mộ, quân đội, xây dựng, tài nguyên, phòng thủ và quyền ra vào, cài đặt. Mỗi nhóm có trang con, nút quay lại, tìm kiếm, lọc và phân trang. Nút bị khóa hiện lý do. Dùng **Options → Language** của Minecraft để đổi ngôn ngữ, và dùng **Settings** của Que để bật hoặc tắt đường ranh hiển thị.

## Thành lập và quản lý lãnh thổ

1. Mở Que Chỉ Huy và bấm **Chọn hai góc**. Nhấp trái vào block có cao độ nền mong muốn. Nhấp phải góc đối diện trong cùng dimension để chọn hình chữ nhật theo X/Z, tính cả hai góc và các cột trên đường biên.
2. Máy chủ kiểm tra quyền, giới hạn thế giới và vùng chồng lấn rồi tự động san nền. Công trình, cây và chất lỏng phía trên Y của góc đầu đều bị dọn. Máy chủ đặt khối cỏ ở Y đó và lấp đất nơi cần trong bốn lớp ngay bên dưới.
3. Máy chủ chia công việc qua nhiều tick và hiển thị phần trăm tiến độ. Khi người chọn ở cùng chiều không gian và chunk tiếp theo được tải, máy chủ tiếp tục từ vị trí đã lưu. Nút **Xác nhận thành lập vương quốc** được mở khóa khi san xong. Quyền sở hữu vùng đầu tiên áp dụng trên toàn bộ chiều cao. Dùng **Lãnh thổ** để thêm căn cứ, mở rộng, thu hẹp, chọn thủ đô, chuyển nhượng hoặc bỏ vùng. **Bản đồ** thể hiện các vùng và cổng đã biết.

Đường ranh trên bản đồ thể hiện quyền sở hữu. Người chơi đi qua ranh giới, đặt và phá block, mở rương và sử dụng nội thất theo quy tắc Minecraft. Tường và cổng đóng có va chạm vật lý. Các lệnh quản lý qua Que Chỉ Huy vẫn kiểm tra quyền.

## Làng Vanilla và vương quốc tự sinh

Trong chunk mới, Minecraft sinh làng Vanilla theo bộ sinh gốc. Vương quốc NPC rộng 128 × 128 block sinh từ bộ cấu trúc `kingdomsofmc:kingdoms` riêng, với cùng kiến trúc theo vùng. Bộ sinh xét khoảng cách với các ứng viên làng để tránh chồng lấn. Để tìm vương quốc Đồng bằng, dùng `/locate structure kingdomsofmc:kingdom_plains`. [Cấu hình sinh thế giới và các mã cấu trúc](INSTALL.md#sinh-làng-và-vương-quốc)

Chunk đã lưu tiếp tục dùng công trình và dữ liệu hiện có. Có thể dẫn dân làng từ Village về lãnh thổ bằng Dây Xích.

## Phòng thủ và quyền ra vào

- Để đăng ký tường, mở **Phòng thủ → Thêm tường**, rồi chọn hai đầu một đoạn tường thẳng bằng Que Chỉ Huy. Xác nhận tên đoạn. Các đoạn tường vật lý của thành tự sinh được nhận diện khi chunk liên quan được tải.
- Trong hồ sơ chiến binh, chọn canh cổng hoặc canh tường rồi chỉ vào công trình thuộc vương quốc. Chỉnh khoảng cách nhận diện trong **Phòng thủ** hoặc qua cấu hình server. Mặc định lính phát hiện trong 10 block tính từ tường và có giới hạn truy đuổi 32 block từ chốt.
- Chế tạo **Cánh Cổng Lớn** trong bàn 3 × 3. Hàng trên đặt song sắt giữa hai thỏi sắt. Hàng giữa đặt vật phẩm Cổng Thành giữa hai song sắt. Hàng dưới đặt ba ván gỗ. Khi lắp thủ công, nhấp mặt trên của khối nền giữa khung cổng, quay mặt vuông góc lối đi. Cánh cổng rộng 11 block, thân cánh cao 6 block và cần rãnh nâng trống đến hàng thứ 13. Thành tự sinh mới có sẵn khung này giữa hai tháp canh.
- Trang **Cổng** cho người có quyền mở, đóng hoặc khóa lối đi. Cổng chính, cổng phụ của thành tự sinh và Cánh Cổng Lớn ở chế độ tự động mở ban ngày khi an toàn và đóng ban đêm hoặc khi có báo động. Cánh Cổng Lớn nâng hạ từng hàng. Chọn **Bật điều khiển tự động** để trở lại lịch.
- Có thể chế tạo **Cổng Thành** 7 × 5 block bằng bốn thỏi sắt, ba song sắt và hai ván gỗ, hoặc đăng ký một hàng 3–11 cổng hàng rào bằng cách chọn hai đầu hàng.
- Cổng đóng chắn lối đi bằng va chạm vật lý. Trong mọi lãnh thổ, đối thủ đi vào được có thể giao chiến, mở kho và phá block ngay cả khi chưa tuyên chiến.
- Trong **Quyền ra vào**, chọn người chơi, NPC hoặc quân đoàn đủ điều kiện rồi chọn phạm vi và thời hạn. Cấp Vàng đề xuất, Lục bảo được ủy quyền có thể cấp theo thời hạn, Kim cương được ủy quyền và Ruby có thể cấp lâu dài. Thu hồi tại cùng trang. Lính canh dùng quyền để nhận diện khách và vẫn phản ứng nếu khách tấn công cư dân.
- **Cấp bậc và huy hiệu** quản lý cấp bậc, bổ nhiệm và quyền được giao. Sáu cấp Copper, Silver, Gold, Emerald, Diamond và Ruby vẫn hiện trước ngực người và NPC trên mô hình hỗ trợ.

## Dân cư, nghề và quân đội

1. Cầm Que Chỉ Huy, nhấp phải một dân làng trưởng thành chưa thuộc vương quốc đang đứng trong lãnh thổ của bạn rồi chọn **Chiêu mộ**. Khi giao dịch thành công, bạn trả 10 Emerald. Dân làng giữ UUID, nhận huy hiệu Đồng và bắt đầu với vai trò công dân chưa có nghề.
2. Mở hồ sơ công dân để **Chỉ định giường**, sau đó chọn nghề. Mỗi cư dân chọn nghề một lần. Thợ xây có thể làm việc khi có giường. Các nghề khác cần công trình tương ứng hoàn thành.
3. Ban đêm, cư dân dừng công việc và tự về giường đã chỉ định. Nếu giường bị phá, người quản lý nhận thông báo. Dùng **Chỉ định giường** để gán lại.

Hồ sơ chiến binh có bốn nhiệm vụ: **Đi theo bảo vệ**, **Canh cổng thành**, **Đi tuần tra** và **Canh trên tường thành**. Khi cầm vũ khí, giáp hoặc khiên, người có quyền nhấp phải lính để trang bị trực tiếp. Đồ cũ trở vào túi của người cấp trang bị. [Điểm làm việc và cấu hình](INSTALL.md#điểm-làm-việc)

### Dẫn dân làng và golem bằng Dây Xích

Đặt ba vật phẩm Xích Sắt Vanilla (`minecraft:iron_chain`) vào cùng một cột trên bàn chế tạo để nhận một **Dây Xích** (`kingdomsofmc:chain_rope`). Có thể xếp tối đa 64 dây trong một ô. Cầm dây rồi nhấp phải dân làng trưởng thành hoặc golem thuộc vương quốc mà bạn có quyền quản lý. Dân làng Vanilla ở ngoài vùng bảo vệ cũng có thể được dẫn. Golem tạm dừng nhiệm vụ trong lúc đi theo.

Trong Sinh tồn, mỗi lần nối dùng một dây. Để tháo, chọn một ô tay chính trống và nhấp phải đúng NPC đang nối với bạn. Dây trở lại túi đồ. Các NPC khác tiếp tục đi theo. Liên kết được lưu và việc đi theo tạm dừng khi người dẫn rời máy chủ, chết hoặc sang dimension khác. Khi NPC chết, quy tắc rơi vật phẩm của sinh vật quyết định việc thả dây đã dùng.

### Warden Golem

**Warden Golem** (Golem Trấn Giữ) là dạng golem phòng thủ của vương quốc, có mô hình và hoạt ảnh riêng. Iron Golem dựng bằng khung sắt chữ T nhận dạng Warden khi người có quyền đăng ký golem hoặc liên kết với lò rèn. Máy chủ giữ UUID khi chuyển dạng. Các chỉ số chiến đấu, Địa Chấn, Xung Phong, Hộ Vệ và sửa chữa dùng cấu hình `ironGolem`. [Cấu hình máy chủ](INSTALL.md#cấu-hình)

## Chiếm đóng

- Máy chủ chặn sát thương giữa thành viên cùng vương quốc. Cung thủ tìm góc bắn khác khi đồng đội chắn đường.
- Để chiếm thành NPC, hạ vua. Cận vệ phản ứng bằng AI chiến đấu. Đòn kết liễu hợp lệ chuyển quyền cho người chơi trực tiếp hạ vua hoặc chủ vương quốc của người lính kết liễu. Người chơi chưa sở hữu vương quốc sẽ kế nhiệm và rời vị trí thành viên cũ nếu có. Nếu người thắng đã sở hữu vương quốc, vùng đất và kho được sáp nhập. Trường hợp vượt giới hạn lưu trữ, quyền tiếp quản được giữ cho người thắng và máy chủ tự thử chuyển giao lại.
- Để đánh chiếm vương quốc người chơi, mở **Phòng thủ** khi đến gần điểm chỉ huy của đối phương. Giữ điểm chỉ huy thực ở thủ đô cùng ít nhất một lính đã huấn luyện. Điểm chỉ huy có thể gắn vào chuông, bục đọc sách hoặc lodestone. Tùy chọn chiến dịch xác định việc nhận cư dân đủ điều kiện hoặc giữ vùng làm căn cứ.
- **Iron Golem** có liên kết lò rèn, yêu cầu sửa chữa và đăng ký cho lãnh thổ. Gia đình và việc sinh dân vẫn dùng giường, thức ăn và điều kiện an toàn. [Điều kiện và phần chưa hỗ trợ](TEST_REPORT.md)

## Kho, công trình và quái vật

- Mở **Tài nguyên → Mở kho chung** để chuyển vật phẩm giữa kho và túi của người chơi. NPC lấy thức ăn, công cụ và nguyên liệu từ kho chung rồi đưa sản phẩm về.
- Vương quốc bắt đầu ở cấp 1. Trong **Vương quốc**, dùng điểm EXP để nâng đến cấp 30. Mỏ dùng cấp vương quốc để xác định tài nguyên mở khóa và sản lượng.
- Rương tự sinh có bảng vật phẩm theo khu. Nhà dân và nhà nghề nghiệp dùng các bảng riêng. Tầng hầm và doanh trại có thêm trang bị phù phép, còn kho hoàng gia có phần thưởng quý nhất. Máy chủ điều chỉnh tỷ lệ, số lượng đồ quý và tỷ lệ phù phép tối đa trong `naturalKingdomLoot`. [Cấu hình máy chủ](INSTALL.md#cấu-hình)
- Mở **Xây dựng** và chọn bản thiết kế để xem hình, kích thước và danh sách nguyên liệu. Mỗi dòng có biểu tượng đại diện, tên nhóm theo ngôn ngữ Minecraft và tổng số lượng trong kho trên số lượng cần. Có thể trả bằng nhiều biến thể cùng nhóm, chẳng hạn các loại ván gỗ hoặc cầu thang. Công trình dùng đúng khối và màu của bản thiết kế.
- Mở Que Chỉ Huy bằng cách nhấp phải vào không khí, chọn **Xây dựng** và chọn bản thiết kế. Đứng phía muốn đặt mặt tiền rồi nhấp block dưới lối vào để chốt hướng. Xem lại tên, vị trí và hướng rồi xác nhận. Máy chủ kiểm tra thợ rảnh, thức ăn và toàn bộ vật liệu trước khi huy động thợ và thu vật liệu. Có thể đặt công trình ngoài lãnh thổ nếu vị trí đáp ứng điều kiện kỹ thuật.
- Thợ xây tiến đến vị trí thao tác, nhìn vào khối đang thi công và đổi vật phẩm ở tay phải theo thao tác. Khối đặt hiển thị đúng theo bản thiết kế. Vật phẩm thu được khi dọn vật cản về kho chung. Nếu kho hết chỗ, thợ xây chờ có chỗ trước khi gỡ khối.
- Khi cần lên cao, thợ xây dùng giàn giáo tre do công trường quản lý. Giàn giáo tạm được lưu cùng công trình, tự dỡ khi không còn cần và không tính vào vật liệu của bản thiết kế.
- Mỗi công trình huy động một thợ xây. Hai thợ của cùng vương quốc có thể nhận hai công trình riêng. Công trình giữ tiến độ và phân công khi chunk tạm dỡ tải. Thợ thử lối khác khi đường bị chặn hoặc giàn giáo hỏng. Mục **Xây dựng** hiển thị giai đoạn, tiến độ và lý do tạm dừng. Có thể đổi mức ưu tiên, tiếp tục, hủy hoặc sửa chữa. Rương đặt từ bản thiết kế được để rỗng.
- Khi bật sinh làng trung cổ, thành mới rộng mặc định 128 × 128 block. Lâu đài có cổng vòm nhô ra, bốn tháp mái tối và tường răng cưa. Hai tầng nổi và kho báu tầng hầm nối bằng cầu thang. Đội hình mặc định có 80 lính và 8 golem vương quốc, gồm 20 lính nội thành và 20 lính tuần tra trên bốn mặt tường. Thành đã lưu giữ quy mô cũ.
- Cư dân làm việc ban ngày và về ngủ trên giường được phân vào ban đêm. Khi thiếu giường, mục Dân cư của Que Chỉ Huy hiển thị số cư dân đang được tải cần chỗ ngủ. Dân thường tìm chỗ trú khi có báo động. Các nhiệm vụ dân sự đã giao tiếp tục vào giờ làm việc.
- Khu dân cư của thành mới có nhà mái bằng viền gỗ đỏ, nhà gỗ mái chữ A và nhà khung gỗ mái đồng xanh. Các lô nằm trong nội thành và lối vào nối với phố chính. Mỗi nhà có hai tầng sinh hoạt, cầu thang trong nhà và tầng hầm riêng với hai rương loot. Các nghề hiện có có công trình và khu làm việc nhận biết được qua hình dáng và vật dụng trưng bày. [Ảnh và báo cáo kiểm thử](TEST_REPORT.md)
- Zombie và Skeleton dùng trang bị và chỉ số Vanilla. Zombie xuất hiện ban đêm và chết dưới nắng trực tiếp. Zombie thường có thể phối hợp theo nhóm. Điều chỉnh quy mô nhóm Zombie sinh tự nhiên bằng `zombie.nightSpawnMultiplier` trong cấu hình máy chủ. [Các tùy chọn máy chủ](INSTALL.md#cấu-hình)
- Người quản trị có thể khảo sát, đặt khu định cư và nâng cấp làng cũ với bộ lệnh riêng. [Danh sách lệnh quản trị](INSTALL.md#quản-trị-khu-định-cư)

## English overview

Kingdoms of Minecraft 2.27.0 runs on Fabric for Minecraft Java 26.3. Use the Command Stick to recruit eligible villagers inside your territory for 10 emeralds. Right-click an NPC on your Chain Rope with an empty main hand to release that NPC and recover the rope. Install the same mod JAR and Fabric API on both client and server. [Installation and administration](INSTALL.md) · [Test coverage](TEST_REPORT.md)
