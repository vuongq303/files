# Kingdoms of Minecraft

Kingdoms of Minecraft là mod quản lý vương quốc dành riêng cho Minecraft Java Edition chạy Fabric. Bản 2.1.0 bổ sung vương quốc trung cổ, quân đồn trú và Iron Golem có kỹ năng phòng thủ. Máy chủ xử lý quyền và trạng thái trò chơi. Lệnh trong chat là giao diện quản lý.

- Mod ID `kingdomsofmc`
- Minecraft Java 26.3 · Fabric Loader 0.20.0 trở lên (khuyến nghị 0.20.1) · Fabric API 0.167.0+26.3 · JDK 25
- [Tải JAR Fabric 2.1.0](releases/kingdoms-of-minecraft-fabric-26.3-2.1.0.jar)
- [JAR Fabric 2.0.1 (bản trước)](https://github.com/vuongq303/files/blob/a8c56824557d7a4f5ff22142d0cde71dbaca0b29/kingdoms-of-minecraft/releases/kingdoms-of-minecraft-fabric-26.3-2.0.1.jar)
- Hướng dẫn build, cài Fabric Client và Dedicated Server trên Windows, chuyển đổi save trong [INSTALL.md](INSTALL.md)
- Thông tin build và kiểm thử khởi động trong [BUILD_REPORT.md](BUILD_REPORT.md)
- Kiểm thử tính năng trong [TEST_REPORT.md](TEST_REPORT.md)
- Thay đổi của phiên bản trong [CHANGELOG.md](CHANGELOG.md)

Dùng `build.bat` trên Windows hoặc `./gradlew clean build` trên Linux để tạo `build/libs/kingdoms-of-minecraft-fabric-26.3-2.1.0.jar`. Xem [báo cáo kiểm thử](TEST_REPORT.md) để biết kết quả biên dịch và kiểm thử trong game.

Cài cùng bản Kingdoms và Fabric API trên client và server. Model, texture và logic hiển thị dân làng nằm trong JAR chính. Các cơ chế vương quốc, chiến đấu và lưu dữ liệu chạy ở phía server hoặc integrated server của Singleplayer.

## Chơi thử

Thực hiện các lệnh này trên Fabric Singleplayer hoặc máy chủ Fabric đã xác nhận nạp được mod. Tạo hai tài khoản thử nghiệm để kiểm tra hành vi nhiều người chơi và quyền chủ vương quốc.

### Thành lập và chiêu mộ

1. Chạy `/kingdom create "VạnXuân"`. Mỗi tài khoản có thể lập một vương quốc. Tên dài 2–24 ký tự, gồm chữ và số. Dấu gạch nối hoặc gạch dưới có thể dùng ở giữa tên. Với tên tiếng Việt, đặt tên trong dấu nháy kép khi nhập lệnh.
2. Đứng trong chunk chưa có chủ và chạy `/kingdom claim`. Dùng `/kingdom territory` để xem dimension, tọa độ chunk và chủ sở hữu. Quyền sở hữu chunk được dùng cho các hệ thống của mod. Bảo vệ block toàn vùng khỏi người chơi khác chưa triển khai.
3. Cầm ngọc lục bảo ở tay chính, tới trong phạm vi 5 block và có tầm nhìn tới dân làng có thể chiêu mộ. Chạy `/kingdom recruit`. Lệnh chọn NPC hợp lệ gần nhất và trừ một viên ngọc lục bảo khi thành công. Dân thường trưởng thành từ vương quốc NPC có thể chuyển sang phe người chơi khi hai bên đang hòa bình.
4. Dùng `/kingdom citizen` để xem hồ sơ công dân gần nhất. Dùng `/kingdom release` để cho người đó rời vương quốc.

| Lệnh | Công dụng |
|---|---|
| `/kingdom info` | Xem tổng quan dân số, quân số và chunk. |
| `/kingdom population` | Xem tổng dân số và tối đa 20 UUID rút gọn. |
| `/kingdom resources` | Xem tài nguyên trong kho. |
| `/kingdom diplomacy` | Liệt kê các đối thủ đang có chiến tranh. |
| `/kingdom language vi` hoặc `/kingdom language en` | Chọn ngôn ngữ phản hồi trong phiên server. Một số thông báo lỗi chi tiết dùng tiếng Anh. |
| `/kingdom disband confirm` | Giải thể vương quốc do bạn sở hữu. |
| `/kingdom debug` | Xem số vương quốc và hồ sơ NPC. Cần quyền quản trị trò chơi. |

### Quản lý kho và công trường

Dùng `/kingdom resources deposit <loại> <số>` với số từ 1 đến 64. Cầm đúng vật phẩm ở tay chính. Mỗi vật phẩm đóng góp một đơn vị tài nguyên.

| Loại | Vật phẩm |
|---|---|
| `food` | Lúa mì |
| `wood` | Thân gỗ sồi |
| `stone` | Đá cuội |
| `iron` | Thỏi sắt |
| `gold` | Thỏi vàng |
| `treasury` | Ngọc lục bảo |

Đứng gần công dân trưởng thành, dùng `/kingdom profession builder` hoặc `/kingdom profession farmer` để phân công. Dùng `/kingdom profession civilian` để chuyển về vai trò dân thường.

Để xây, chọn một nền phẳng, chắc, kích thước 5 × 5 nằm gọn trong một chunk thuộc vương quốc. Đứng ở góc tây bắc của nền, với chân ở cao độ đặt block đầu tiên. Giữ trống 4 block phía trên cho nhà hoặc 5 block cho tháp. Chạy `/kingdom build hut` hoặc `/kingdom build watchtower`. Bước ra khỏi ô xây và ở cách đó tối đa 32 block để thợ làm việc khi chunk được tải. Công việc cần quyền sửa block và gamerule cho mob tác động tới thế giới. Dùng `/kingdom build status` để xem tiến độ và `/kingdom build cancel` để hủy. Chi phí được trừ theo block đã đặt. Các block đã đặt vẫn tồn tại khi hủy.

| Bản thiết kế | Gỗ | Đá |
|---|---:|---:|
| `hut` | 56 | 15 |
| `watchtower` | 39 | 16 |

Để làm ruộng, chọn một ruộng lúa mì sẵn, đứng ở cùng độ cao với cây trồng trong chunk của vương quốc và chạy `/kingdom field mark`. Nông dân thu hoạch lúa mì chín trong vùng lân cận, trồng lại và chuyển một đơn vị lương thực mỗi cây vào kho. Dùng `/kingdom field clear` để bỏ khu vực ruộng đã giao.

### Huấn luyện và chiếm đóng

1. Đứng gần một công dân trưởng thành và chạy `/kingdom army train guard` hoặc `/kingdom army train infantry`. Huấn luyện dùng ba đơn vị lương thực và một đơn vị sắt. Thời gian mặc định là 600 tick, khoảng 30 giây ở 20 TPS. Xem kết quả với `/kingdom army list`.
2. Dùng `/kingdom army follow` để tập hợp quân, `/kingdom army hold` để giữ vị trí hoặc `/kingdom army defend` để phòng thủ trước zombie ở lãnh thổ nhà. Lệnh `/kingdom army retreat` tập hợp quân về vị trí của người chơi trong chunk thuộc vương quốc. Lệnh quân sự hiện tại chỉ tồn tại trong phiên server.
3. Dùng `/kingdom war declare <đối-thủ>` để tuyên chiến với một vương quốc. `/kingdom army attack <đối-thủ>` lệnh cho lính ở gần giao chiến với lính vương quốc đó.
4. Đưa quân đến chunk của đối thủ và chạy `/kingdom army capture`. Chủ vương quốc tấn công và ít nhất một lính phải hiện diện trong chunk. Chiếm đóng yêu cầu 600 tick kiểm soát đủ điều kiện, trong khi chủ và lính phía phòng thủ vắng mặt. Để kết thúc chiến tranh bằng thương lượng, cả hai chủ vương quốc dùng `/kingdom peace <đối-thủ>` với tên phía còn lại.

Các thao tác cần chủ vương quốc được kiểm tra theo UUID người chơi. Lệnh quản trị `/kingdom castle place` đặt mẫu lâu đài xác sống. Khu định cư trung cổ dùng các lệnh riêng bên dưới.

### Phát triển dân số

Tạo khu định cư trong chunk vương quốc, chuẩn bị giường trống có thể tiếp cận và giữ ít nhất sáu đơn vị lương thực trong kho. Khi chủ vương quốc ở gần hai công dân trưởng thành khỏe mạnh, cùng phe và tương thích, hệ thống có thể lập gia đình và sinh một dân làng con nếu xung quanh an toàn. Em bé được đưa vào dân số và lưu liên kết cha mẹ sau khi xuất hiện thành công. Chức năng này có thể tắt trong cấu hình server.

### Ngoại hình dân làng

Dân làng trưởng thành cao 1,85 block theo mặc định, với hitbox và tầm mắt thay đổi theo kích thước. Trẻ em nhỏ hơn và tăng kích thước khi trưởng thành. Client Fabric hiển thị model humanoid hai tay độc lập. Tên do mod cũ sinh được gỡ khi dân làng tải vào thế giới. Thông tin dân làng xem qua `/kingdom citizen`. Bảng tên mặc định tắt. Bảy vùng có texture riêng cho nam, nữ, bé trai và bé gái. Ngoại hình gắn với UUID và loại dân làng đã lưu. Lớp trang phục nghề hoặc quân sự phủ lên texture cơ sở. Các tùy chọn hiển thị nằm trong `config/kingdomsofmc-client.json`.

### Xác sống và lâu đài

- Zombie và Skeleton dạng người được kiểm tra trang bị khi vào thế giới. Bộ giáp có bốn món Diamond hoặc Netherite với enchantment tương thích. Vũ khí được chọn theo họ mob và vai trò. Giữ khoảng cách với các đơn vị dùng cung, nỏ hoặc đinh ba.
- Độ bền vô hạn mặc định áp dụng cho kiếm, rìu, giáo, cung, nỏ, đinh ba và chùy. Các tag vũ khí hỗ trợ tích hợp với mod khác. Mending được lọc khỏi vật phẩm, sách, loot và giao dịch theo cấu hình.
- Dùng `/locate structure kingdomsofmc:undead_castle` để tìm lâu đài ở vùng đồng bằng, đồng bằng hoa hướng dương, đồng bằng tuyết, savanna hoặc meadow. Lâu đài tự sinh ở chunk mới. Quản trị viên có thể thử `/kingdom castle place` ở nơi có nền phẳng 15 × 15, thể tích trống 15 × 15 × 8 và các chunk xung quanh đã tải.
- Đánh bại hoặc đẩy lùi quân đồn trú. Trong Survival hoặc Adventure, đứng ở điểm kiểm soát vàng trong sân, chạy `/kingdom castle capture` và giữ vị trí trong 600 tick. Khi giữ thành công, chunk của điểm kiểm soát thuộc vương quốc. Một đối thủ hoặc quân đồn trú vào phạm vi sẽ ngắt tiến độ.

### Vương quốc trung cổ và Iron Golem

Khi bật thay thế làng, các chunk mới tạo vương quốc theo biome. Vua có vương miện, áo choàng và trang phục riêng. Quân đồn trú gồm lính canh cổng, lính canh tường, lính tuần tra và đơn vị tầm xa. Quân sự dùng trang bị theo cấu hình. Vua và dân thường mặc trang phục theo vai trò.

Thợ mỏ và thợ mộc thu vật liệu từ bãi làm việc của vương quốc. Bãi chỉ cung cấp số khối hiện có. Người vận chuyển đưa vật phẩm ở thùng tiếp nhận vào tài nguyên chung. Thợ xây dùng đá trong kho để vá một số vị trí trên tường. Thợ rèn dùng sắt trong kho để sửa Golem đã tới trạm.

- `/kingdom medieval inspect` xem khu định cư tại vị trí hiện tại và trạng thái Iron Golem gần đó.
- Để chiếm một vương quốc độc lập, tuyên chiến với tên trong kết quả inspect. Hạ vua và đẩy lùi quân phòng thủ, sau đó dùng `/kingdom medieval capture` ở ngai vàng trong Survival hoặc Adventure. Giữ điểm trong 600 tick. Đối thủ tranh điểm hoặc quân đồn trú trở lại sẽ ngắt tiến độ.
- Iron Golem có Địa Chấn, Xung Phong và Hộ Vệ, mỗi kỹ năng có hồi chiêu. Golem có thể rút lui tìm khu sửa chữa khi máu thấp. Mặc định, đợt sửa chữa dùng sắt trong kho và cần thợ rèn, trạm sửa chữa.
- Chủ vương quốc có thể dùng `/kingdom medieval link_golem <x> <y> <z>` để liên kết golem do người chơi xây với một thợ rèn trưởng thành đã chiêu mộ và trạm trên đất đã nhận. Thợ rèn có thể thuộc nghề chế tạo giáp, công cụ hoặc vũ khí. Đứng gần golem và nhập tọa độ block rèn.

[Hướng dẫn quản trị và nâng cấp làng cũ](INSTALL.md#quản-trị-khu-định-cư)

## Các phần của dự án

| Đường dẫn | Nội dung |
|---|---|
| `src/main` | Lớp tích hợp Fabric, lệnh, cập nhật thực thể và xử lý thế giới ở phía server. |
| `src/client` | Model, render và hoạt ảnh chạy trên client. |
| `core` | Mô hình vương quốc, tài nguyên, lãnh thổ, ngoại giao và hồ sơ NPC. Chạy được bộ kiểm thử riêng bằng Gradle. |

## English overview

Kingdoms of Minecraft 2.1.0 runs exclusively on Fabric for Minecraft Java Edition 26.3. It includes server-side kingdom management, upgraded undead and client-side humanoid villager rendering in one mod JAR. Install Fabric API alongside it. The independent Java core supports automated tests without a Minecraft runtime. See [INSTALL.md](INSTALL.md) for build and server setup, and [TEST_REPORT.md](TEST_REPORT.md) for verified outcomes and feature status.
