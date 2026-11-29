# Kingdoms of Minecraft

Kingdoms of Minecraft 2.2.0 là mod quản lý vương quốc cho Minecraft Java Edition 26.3 chạy Fabric. Cầm **Que Chỉ Huy** để quản lý lãnh thổ, dân cư, quân đội và kho trong game. Máy chủ kiểm tra quyền và lưu dữ liệu. JAR chứa cả giao diện, model dân làng và huy hiệu.

- Minecraft Java 26.3 · Java 25 · Fabric Loader từ 0.20.0, khuyến nghị 0.20.1 · Fabric API 0.167.0+26.3
- Cài cùng bản trên client và Dedicated Server. [Tải JAR 2.2.0](releases/kingdoms-of-minecraft-fabric-26.3-2.2.0.jar) · [Cài đặt, build và quản trị](INSTALL.md)
- [Nhật ký thay đổi](CHANGELOG.md) · [Báo cáo build](BUILD_REPORT.md) · [Báo cáo kiểm thử](TEST_REPORT.md) · [Báo cáo chuyển đổi dữ liệu](MIGRATION_REPORT.md)
- [JAR 2.1.0 cho thế giới chưa nâng cấp](releases/kingdoms-of-minecraft-fabric-26.3-2.1.0.jar)

## Que Chỉ Huy

Vào thế giới lần đầu với bản này để nhận một que. Có thể chế tạo thêm bằng một gậy và một ngọc lục bảo, đặt ở bất kỳ hai ô nào trong bàn chế tạo. Que có tên màu vàng và hiệu ứng ánh tím. Quyền được xác định bằng UUID, cấp bậc và nhiệm vụ của nhân vật trên máy chủ, nên người nhặt được que không nhận quyền của chủ cũ.

| Thao tác khi cầm que | Kết quả |
|---|---|
| Nhấp phải vào không khí | Mở bảng điều khiển. |
| Nhấp phải dân làng, Wanderer, quân lính, vua hoặc Golem | Mở thông tin và các thao tác theo đối tượng. |
| Giữ Shift và nhấp phải | Mở vòng lệnh quân sự nhanh. |
| Nhấp trái rồi nhấp phải block trong chế độ chọn vùng | Đặt hai góc, không phá block ở góc thứ nhất. |
| Nhấp phải block hoặc thực thể sau khi chọn nhiệm vụ | Gửi đích của nhiệm vụ tương ứng. |
| Nhấn Escape trong lúc chọn góc hoặc đích | Hủy chế độ chọn hiện tại. |

Bảng điều khiển có tìm kiếm, phân trang, bản đồ tọa độ và nhật ký. Bấm một mục để xem chi tiết. Nút bị khóa hiện lý do khi trỏ chuột. Các thao tác đổi quyền hoặc dữ liệu quan trọng có bước xem lại và xác nhận. Chọn ngôn ngữ giao diện và chế độ hiện đường biên trong **Settings**. Một số nội dung do máy chủ sinh hiện dùng tiếng Anh.

## Thành lập và quản lý lãnh thổ

1. Mở **Founding → Choose two corners**. Nhấp trái một block làm góc thứ nhất, nhấp phải góc đối diện trong cùng dimension. Nhấp lại góc thứ nhất để chọn lại.
2. Bảng **Selected area** ghi hai tọa độ, chiều rộng, chiều dài và diện tích. Mốc đang chọn màu vàng, vùng hợp lệ màu xanh lá và vùng xung đột màu đỏ. Khi ở trong lãnh thổ của mình, có thể thấy đường biên màu xanh dương.
3. Chọn tên, màu, biểu tượng và độ cao bảo vệ. Mặc định hình chữ nhật theo X/Z bảo vệ toàn bộ độ cao xây dựng. Có thể chọn giới hạn giữa hai cao độ của hai góc. Kiểm tra rồi xác nhận. Máy chủ kiểm tra lại chồng lấn và giới hạn.
4. Dùng **Territory** để thêm căn cứ, mở rộng, thu hẹp, chọn thủ đô, chuyển nhượng hoặc bỏ vùng. Các chunk từ bản cũ vẫn dùng quy tắc cũ. **Map** thể hiện vùng và cổng đã biết theo dimension. Cuộn để thu phóng, kéo để di chuyển và bấm vùng để xem tọa độ.

Khu vực mới kiểm tra quyền tại biên giới và tại các thao tác như đặt hoặc phá block, mở kho, dùng cửa và tấn công. Cấp bậc, bổ nhiệm quân sự và quyền được giao độc lập với nhau. Chiến tranh chỉ mở cơ hội đánh chiếm cổng để vào một hành lang giới hạn thời gian. Xem [cấu hình bảo vệ](INSTALL.md#cấu-hình) và [phạm vi kiểm thử](TEST_REPORT.md).

## Cổng, huy hiệu và khách

- Dùng **Gates → Select gate blocks** để khảo sát một hàng 3–11 cổng hàng rào liền nhau, cùng hướng và ở biên lãnh thổ. Vùng đi qua cao 3–6 block. Chọn hai góc ở chân cổng để dùng chiều cao mặc định 3 block. Sau khi đăng ký, trang cổng hiển thị trạng thái và số lính gác. Chọn một lính trong **Army** trước khi bấm **Assign selected soldier**. Các cổng khu định cư NPC tự sinh được đăng ký khi cấu trúc được nhận diện.
- **Ranks and badges** quản lý cấp bậc, quyền ủy nhiệm, bổ nhiệm quân sự, cấp lại hoặc thu hồi huy hiệu và loại thành viên. Huy hiệu hiển thị trước ngực, trên giáp, theo trạng thái máy chủ. Sáu cấp là Copper, Silver, Gold, Emerald, Diamond và Ruby.
- **Issue visitor pass** trên cổng nhận UUID tài khoản, thời hạn, khu vực và loại truy cập. Chọn quyền đi qua, giao dịch, dùng kho hoặc xây dựng theo nhu cầu. Thẻ khách chỉ có quyền trong phạm vi đã chọn. Thu hồi trong cùng trang **Gates**.
- Khi đang chiến tranh, chiếm và đi qua cổng hợp lệ trước khi giữ điểm ở phía trong. Với lãnh thổ hình chữ nhật, người chỉ huy cần thêm quyền quản lý lãnh thổ và phải xác nhận **Annex territory** trước khi quyền vào qua cổng hết hạn. Với thành NPC cũ, tiếp tục tới ngai vàng theo quy tắc chiếm thành.

| Cấp | Quyền cơ bản hoặc loại quyền được giao |
|---|---|
| Copper | Qua cổng hợp lệ và tương tác công cộng. |
| Silver | Đủ cấp nhận quyền chiêu mộ. |
| Gold | Đủ cấp nhận quyền quản kho, huấn luyện và điều quân. Điều quân còn cần bổ nhiệm quân sự. |
| Emerald | Đủ cấp nhận quyền xây, quản cổng, cấp thẻ khách và đăng ký sinh vật. |
| Diamond | Đủ cấp nhận quyền quản lý cấp bậc, thành viên, lãnh thổ và ngoại giao. |
| Ruby | Quyền người cai trị của vương quốc. |

Máy chủ kiểm tra quyền được giao và khu vực áp dụng của từng thao tác quản lý. Người được cấp huy hiệu chỉ quản lý cấp thấp hơn khi có quyền tương ứng. Cấp Ruby gắn với người cai trị và không xuất hiện trong danh sách cấp huy hiệu thông thường.

## Dân cư, nghề và quân đội

Nhấp phải một **Wanderer** để xem giới tính, tuổi, máu, nghề cũ, kỹ năng và điều kiện nhận việc. Wanderer là dân lang thang có model dân làng, xuất hiện ở khu tự nhiên và các vùng gần khu định cư. Các lựa chọn chiêu mộ dùng 8 bánh mì, 2 ngọc lục bảo hoặc 4 thỏi vàng, tùy điều kiện hiển thị. Khi nhận việc, họ giữ UUID và nhận huy hiệu Copper. Dùng **Follow or stop** hoặc **Travel to a base** trong hồ sơ để giao di chuyển.

Trong **Professions → Designate workplace**, chọn nghề rồi nhấp phải điểm làm việc trong lãnh thổ. Ví dụ chọn cây lúa mì trên đất ruộng cho nông dân, lò luyện có thỏi sắt thành phẩm cho thợ rèn, hoặc chuông chợ cho thương nhân. Người vận chuyển cần chọn hai thùng khác nhau, nguồn trước và đích sau. Thợ xây làm theo bản thiết kế đang hoạt động. [Các loại điểm làm việc](INSTALL.md#điểm-làm-việc)

- **Army** cho phép chọn một lính hoặc cả nhóm ở gần. Mở hồ sơ công dân trưởng thành để huấn luyện. Vòng lệnh nhanh hỗ trợ đi theo, giữ vị trí, phòng thủ, rút lui, tập hợp ở doanh trại và chỉ định điểm tuần tra hoặc đối tượng cần bảo vệ. Để giải ngũ, mở hồ sơ lính, chọn **Discharge at an armory barrel** rồi nhấp phải thùng chứa phù hợp trong lãnh thổ để gửi trả trang bị.
- **War** và **Diplomacy** có tuyên chiến, hòa ước và các điểm chiếm đóng. Chiếm ngai vàng hoặc lâu đài xác sống vẫn cần kiểm soát vị trí theo điều kiện của khu vực và chờ tiến độ.
- **Iron Golems** có yêu cầu sửa chữa, đăng ký cho lãnh thổ và chọn block lò rèn. Golem có các kỹ năng Địa Chấn, Xung Phong và Hộ Vệ. Lò rèn, thợ rèn và sắt trong kho vẫn cần thiết để sửa.
- Trẻ em và các quan hệ gia đình vẫn được quản lý theo vòng đời. Hai công dân trưởng thành khỏe mạnh cần cùng phe, nơi an toàn, giường có thể đến và lương thực để hình thành gia đình mới.

## Kho, công trình và quái vật

- **Resources** cho nộp vật phẩm vào kho vương quốc. Lúa mì, thân gỗ sồi, đá cuội, thỏi sắt, thỏi vàng và ngọc lục bảo lần lượt bổ sung lương thực, gỗ, đá, sắt, vàng và ngân khố.
- **Buildings** có nhà nhỏ và tháp canh. Chọn nền phẳng 5 × 5 trong lãnh thổ và đứng ở góc tây bắc, ở cao độ block xây đầu tiên. Nhà cần 56 gỗ và 15 đá, tháp cần 39 gỗ và 16 đá. Thợ xây cần nền hợp lệ, không gian trống và chunk đang tải. Công việc thu hoạch có thể dùng **Mark farm here** cho ruộng lúa mì đã trồng.
- Khi bật sinh làng trung cổ, khu định cư theo biome xuất hiện trong chunk mới. Xác sống vẫn có trang bị Diamond hoặc Netherite, và lâu đài xác sống có quân đồn trú. Các tùy chỉnh về độ bền, Mending và trang bị nằm trong cấu hình máy chủ.
- Người quản trị có thể khảo sát, đặt khu định cư và nâng cấp làng cũ với bộ lệnh riêng. [Danh sách lệnh quản trị](INSTALL.md#quản-trị-khu-định-cư)

## English overview

Kingdoms of Minecraft 2.2.0 runs on Fabric for Minecraft Java 26.3. Use the Command Stick to manage server-authorized territories, residents, troops, gates, visitor permits, and badges. Install the same mod JAR and Fabric API on both client and server. [Installation and administration](INSTALL.md) · [Test coverage](TEST_REPORT.md)
