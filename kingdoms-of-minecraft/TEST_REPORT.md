# Báo cáo kiểm thử

## Fabric 2.0.1 cho Minecraft 26.3

| Hạng mục | Kết quả |
|---|---|
| Môi trường nền sạch | Hai lượt GameTest trên thế giới mới đều đỗ `minecraft:always_pass`. Lượt đầu chạy Vanilla 26.3. Lượt sau dùng Fabric Loader 0.20.1, Fabric API 0.167.0+26.3 và mô-đun GameTest chính thức. [XML Vanilla](build/reports/kingdoms-2.0.1-baseline-vanilla.xml) · [XML Fabric API](build/reports/kingdoms-2.0.1-baseline-fabric-api.xml) |
| Build sạch, kiểm tra JAR và bộ kiểm thử lõi | Đỗ trên Linux và Java 25. |
| GameTest Minecraft | Đỗ 5/5 trên Loader 0.20.1 qua Gradle. Cả năm test của mod và một test Vanilla đỗ với JAR phân phối trên Loader 0.20.0. |
| Trang bị Zombie/Skeleton, độ bền và Mending | GameTest xác nhận trang bị xác sống, bảo vệ vũ khí và loại Mending trong khi giữ enchant khác. |
| Tạo và chiếm lâu đài | GameTest xác nhận vị trí kiểm soát, quân đồn trú và chiếm đóng. |
| Dedicated Server và Fabric Client | Trình khởi chạy máy chủ chính thức với Loader 0.20.1 báo `Done`. Client đồ họa dùng Loader 0.20.0, runtime Microsoft Java 25 và cùng JAR 2.0.1 đã vào qua loopback. |
| Lệnh và chiếm chunk qua kết nối thực | Tạo `QARealm`, chiếm một chunk và đọc lại thống kê. Kết quả `/kingdom info` xuất hiện trong cửa sổ chat của client. [Ảnh phiên localhost](build/reports/kingdoms-2.0.1-localhost.png) |
| Dân làng trong bản sao thế giới đã tạo sẵn | Client 2.0.1 mở bản sao của thế giới thử có từ trước khi cài mod. Quan sát mô hình hai tay độc lập, nam và nữ, trẻ em, trang bị và đủ bảy vùng Plains, Desert, Savanna, Taiga, Snow, Swamp và Jungle. [Ảnh kiểm thử](build/reports/kingdoms-2.0.1-villagers.png) |
| Lưu và khởi động lại | Máy chủ dừng sạch, khởi động lại với cùng JAR và nạp một vương quốc. Dữ liệu lưu giữ đúng `QARealm` và chunk Overworld `(0, -1)`. |
| Cấu hình chưa xác nhận | Máy Windows, xác thực tài khoản trực tuyến, nhiều người chơi đồng thời, các mod khác và thế giới thật của người dùng. |

Ngoại hình dân làng lấy từ UUID, tuổi, kiểu vùng, nghề và trang bị của thực thể Vanilla. Minecraft đồng bộ thực thể và trang bị. Hồ sơ gia đình, quân đội và lệnh điều quân được quản lý ở máy chủ. Phiên kết nối xác nhận phản hồi lệnh trong chat. Đồng bộ toàn bộ trạng thái gia đình và NPC giữa nhiều người chơi chưa được kiểm thử.

Xem [BUILD_REPORT.md](BUILD_REPORT.md) để biết các cấu hình lỗi đã tái hiện và phiên bản dependency. Hai báo cáo GameTest là [Loader 0.20.1 qua Gradle](build/reports/kingdoms-2.0.1-gametest.xml) và [JAR phân phối trên Loader 0.20.0](build/reports/kingdoms-2.0.1-packaged-loader-0.20.0.xml).

## Fabric 2.0.0 cho Minecraft 26.3

Các kết quả dưới đây được ghi khi bàn giao 2.0.0. Đợt kiểm tra lại JAR 2.0.0 và các lỗi phụ thuộc nằm trong [BUILD_REPORT.md](BUILD_REPORT.md).

| Hạng mục | Kết quả |
|---|---|
| Phiên bản Fabric | Mẫu chính thức cho 26.3 dùng Fabric Loader 0.20.1, Fabric API 0.167.0+26.3, Java 25 và Gradle Wrapper 9.8.2. [Cấu hình mẫu](https://github.com/FabricMC/fabric-example-mod/blob/26.3/gradle.properties) · [Gradle Wrapper của mẫu](https://github.com/FabricMC/fabric-example-mod/blob/26.3/gradle/wrapper/gradle-wrapper.properties) |
| Kết nối dependency | Sau khi cập nhật mạng, Fabric Maven và Fabric Meta đều trả HTTP 200. Gradle đã tải dependency chính thức. |
| Mô hình Java | `./gradlew --offline --no-daemon -PcoreOnly :core:check` đỗ trên Gradle 9.8.2: kiểm tra blueprint, bốn kịch bản vương quốc và các nhóm quản lý hồ sơ NPC. |
| Build chính | `./gradlew clean build` đỗ trên Linux với Gradle Wrapper 9.8.2, JDK 25 và Loom 1.19.6 do cấu hình `1.19-SNAPSHOT` phân giải. Đã xác minh cấu trúc ZIP, metadata Fabric, 73 lớp và 105 texture trong JAR. |
| Kiểm tra chữ ký Java | Đỗ riêng cho source set máy chủ, client và GameTest khi đối chiếu với bytecode Minecraft 26.3, module Fabric API đã phát hành và Mixin. Lần kiểm tra cuối dùng Fabric Loader 0.20.1 biên dịch từ mã nguồn chính thức. Đây là kiểm tra tĩnh ngoài Loom. |
| GameTest | `./gradlew runGameTest` đỗ 5/5 với Fabric Loader 0.20.1 và Minecraft 26.3. Đã kiểm tra lệnh vương quốc, các biến thể xác sống, độ bền, loại Mending khỏi sách và chiếm lâu đài có quân đồn trú. Kết quả XML nằm trong `build/reports/kingdoms-game-tests.xml`. |
| Dedicated Server | Máy chủ Minecraft 26.3 với Fabric Loader 0.20.1 biên dịch từ mã nguồn chính thức, Fabric API 0.167.0+26.3 đã phát hành và lớp mod chẩn đoán đã nạp world data và báo `Done` trên loopback. Trình khởi chạy máy chủ Fabric chính thức cũng đã nạp JAR Loom, nhận diện mod và tạo cấu hình trước khi dừng ở bước yêu cầu chấp thuận EULA. |
| Registry enchantment | Đọc registry datapack của Minecraft 26.3 và chạy bộ chọn enchant trên 19 loại trang bị. Đỗ kiểm tra cấp tối đa, đúng loại vật phẩm, tương thích và không có Mending hoặc lời nguyền. |
| Quy tắc vật phẩm | Probe bằng registry Minecraft 26.3 xác nhận các vũ khí tầm xa, đinh ba và chùy được phục hồi mặc định, cuốc và mũ giáp chỉ được bảo vệ khi bật tùy chọn. Xóa Mending ở cả hai component và giữ Sharpness. Probe chưa áp dụng Mixin. |
| Worldgen lâu đài | Máy chủ Minecraft 26.3 đã tải datapack, tìm được lâu đài mới, thấy đúng một marker, ba Zombie, hai Skeleton và khối vàng ở điểm kiểm soát. GameTest Fabric chẩn đoán đã xác nhận quân đồn trú và chiếm điểm kiểm soát. |
| Kiểm tra thực thể trên máy chủ chẩn đoán | Triệu hồi 13 biến thể Zombie và Skeleton, gồm hai dạng trẻ em. Kiểm tra đủ 65 vị trí giáp và vũ khí bằng dữ liệu thực thể. Tất cả đạt cấp trang bị và enchant yêu cầu. |
| Độ bền và Mending trong runtime chẩn đoán | Đỗ 200 lượt thay đổi độ bền trên 10 mẫu vũ khí. Giáp và cuốc vẫn hao mòn mặc định. Lệnh Mending bị từ chối, sách cũ giữ Sharpness và giao dịch Librarian được đổi sang Protection. |
| Lưu và khởi động lại | Máy chủ chẩn đoán dừng sạch rồi nạp lại đúng tên vương quốc thử, 17 lương thực và chunk đã nhận. |
| Multiplayer, localhost và server online | Chưa kiểm thử kết nối nhiều client, đăng nhập từ client vào Dedicated Server hoặc server công khai. |
| Kiểm tra trực quan dân làng | Client Minecraft 26.3 dùng Fabric Loader 0.20.1 và Fabric API 0.167.0+26.3 đã nạp chính JAR Loom ở trên, vào thế giới Singleplayer thử nghiệm và hiển thị bảy vùng, người lớn và trẻ em, tay độc lập, giáp và công cụ. Ảnh kiểm thử nằm tại `build/reports/villagers-fabric-26.3.png`. |

SHA-256 của `kingdoms-of-minecraft-fabric-26.3-2.0.0.jar` là `bbdc7c82858083d78ec76719856e5dbee82bb6527b4f4693ee2a2691b35f4e89`.

## Trạng thái tính năng

| Tính năng | Tình trạng xác nhận cho Fabric |
|---|---|
| Lệnh, tài nguyên, lãnh thổ, ngoại giao và lưu dữ liệu vương quốc | Mô hình Java và dữ liệu từ dự án được dùng lại. Cần xác nhận lệnh, quyền hạn và tải lại thế giới trên Fabric. |
| Chiêu mộ, gia đình, huấn luyện, nông dân, xây theo bản thiết kế | Cơ chế từ bản trước được chuyển vào lớp tích hợp Fabric. Cần kiểm thử lại trong game. |
| Zombie và các biến thể, Skeleton và các biến thể | Có lớp trang bị bốn món giáp Diamond/Netherite và vũ khí, cùng kiểm tra tự trang bị lại theo lịch. Mục tiêu là các lớp Vanilla dạng người `Zombie`, `Giant` và `AbstractSkeleton`. Bao gồm Parched và Zombified Piglin. Các thú cưỡi và động vật xác sống dùng cơ chế riêng của Minecraft. Biên dịch riêng module đã đỗ. Triệu hồi qua lệnh trên máy chủ Fabric chẩn đoán đã đỗ. Còn cần kiểm thử sinh tự nhiên, trứng, bẫy sinh quái, chuyển đổi và nâng cấp thực thể cũ. |
| AI cận chiến và tầm xa, cân bằng vật phẩm rơi | Có mã chọn vũ khí theo họ mob, mục tiêu chiến đấu theo loại vũ khí, chỉ số theo cấp bậc và xác suất rơi theo món, chất liệu, enchant và Looting. Chưa thử tấn công/rơi đồ trong game. Chiến thuật bao vây, đội hình và rút lui phối hợp của xác sống chưa hoàn thiện. |
| Độ bền vô hạn và loại Mending | Có Mixin cho độ bền, thuộc tính enchant, vật phẩm cũ, loot và giao dịch. Biên dịch riêng bảy lớp với JDK 25, Minecraft 26.3 và Fabric Mixin đã đỗ. Mixin đã được nạp trong phiên chẩn đoán. Còn cần thử toàn bộ thao tác đe, loot và kho đồ trong bản phát hành. |
| Ngoại hình dân làng | Có model humanoid hai tay, 84 texture cơ sở cho nam/nữ và bé trai/bé gái ở bảy vùng, 14 lớp nghề và bảy lớp quân sự theo vùng. Cách chọn dựa trên UUID, Villager Type và trang bị hiện tại. Biểu hiện ngủ, ngồi khi cưỡi, di chuyển, tay cầm vật phẩm và tư thế chiến đấu dùng model client. Ngoại hình, đồ cầm tay và giáp đã được quan sát trong client Minecraft 26.3. Hoạt ảnh khi đi, ngủ và chiến đấu vẫn cần kiểm thử riêng. |
| Chuyển thế giới cũ | Cần thử một bản sao có dân làng đã giao dịch, thực thể và rương từ bản trước. |
| Lâu đài, đồn trú và chiếm đóng | Có mẫu jigsaw, quân đồn trú, lệnh đặt và kiểm soát điểm vàng theo thời gian. Sinh ở chunk mới đã được xác nhận qua datapack. GameTest xác nhận việc đặt mẫu, quân đồn trú, giữ điểm trong 600 tick và hủy khi rời điểm. |
| Tù binh, vương quốc NPC và chiến tranh giữa nhiều phe NPC | Chưa hoàn thiện. |
| Hiệu năng TPS | Chưa có kết quả đo trên Fabric. |

## Kịch bản xác nhận trong game

1. Khởi động bản Fabric Client và Dedicated Server từ cùng JAR. Kiểm tra log nạp mod và hình ảnh dân làng trên client. Kiểm tra bảy biến thể Plains, Desert, Savanna, Taiga, Snow, Swamp và Jungle, trẻ em và người lớn, hai giới tính, nghề nghiệp, công cụ và chuyển động.
2. Tạo các biến thể xác sống bằng spawn egg và lệnh summon rồi kiểm tra trang bị. Thử Zombie, Baby Zombie, Husk, Drowned, Zombie Villager, Baby Zombie Villager, Skeleton, Stray, Bogged, Wither Skeleton, Parched, Zombified Piglin và Giant. Ghi riêng kết quả spawn tự nhiên, mob spawner và chuyển đổi thực thể.
3. Kiểm tra bốn vị trí giáp, chất liệu, vũ khí, cấp enchantment và tương thích enchantment. Đánh thử từ xa và cận chiến. Thử mất hoặc thay món trang bị, kiểm tra khôi phục và vật phẩm rơi sau khi chết.
4. Trên bản sao thế giới cũ, thử sách nhiều enchantment, đồ đã hao mòn, giao dịch cũ ở Librarian, kho đồ, Ender Chest và item nhận từ loot. Kiểm tra các enchantment hợp lệ vẫn tồn tại. Thử sử dụng từng loại vũ khí nhiều lần và kiểm tra độ bền thực tế.
5. Kết nối hai client đồng thời. Tạo, nhận chunk và giải thể vương quốc trên bản thử. Kiểm tra chiêu mộ, lệnh, gia đình, xây dựng và chiếm đóng. Dùng `stop`, khởi động lại và đối chiếu thực thể, dữ liệu và trạng thái hiển thị trên hai client.

## Kết quả lịch sử

Trước lần chuyển sang Fabric, `./gradlew clean build` và hai GameTest của NeoForge 26.3.0.102 đã đỗ. GameTest kiểm tra lệnh vương quốc cơ bản, vũ khí Zombie và giới hạn rơi vũ khí do mod cấp. JAR lịch sử `releases/kingdoms-of-minecraft-neoforge-26.3-1.0.0.jar` có SHA-256 `79d5e783fa24264bcff2688eab4f20abbaafa503fd298fa73041db50259e7279`. Forge 26.2 trước đó cũng có build và hai GameTest riêng. Các kết quả lịch sử dùng để đối chiếu hồi quy. [Commit lịch sử NeoForge](https://github.com/vuongq303/files/tree/6e303ef57e687d74d5859dccc40012973e1173aa/kingdoms-of-minecraft) · [Bản phát hành lịch sử Forge 26.2](https://github.com/vuongq303/files/blob/3786105d7200730830b8a797ea64c86f25549706/kingdoms-of-minecraft/releases/kingdoms-of-minecraft-1.0.0.jar)
