# Cài đặt Kingdoms of Minecraft 2.29.0

Bản mod dành riêng cho Minecraft Java Edition 26.3 chạy Fabric. Cài cùng JAR mod trên client Java và Dedicated Server.

## Phiên bản và dependency

| Thành phần | Phiên bản |
|---|---|
| Minecraft Java Edition | 26.3 |
| Fabric Loader | Tối thiểu 0.20.0. Khuyến nghị 0.20.1. |
| MixinExtras | Tối thiểu 0.5.5, do Fabric Loader đi kèm. |
| Fabric API | 0.167.0+26.3 |
| JDK | 25, 64 bit |
| Gradle Wrapper | 9.8.2 |
| Fabric Loom | 1.19.6 |

Dự án dùng mẫu chính thức của Fabric cho Minecraft 26.3 với Loom và tên lớp Minecraft đã được phát hành ở dạng rõ. Cài Fabric API cùng JAR Kingdoms trên cả server và client để mở giao diện, nhận Que Chỉ Huy và hiển thị huy hiệu. [Cấu hình mẫu Fabric 26.3](https://github.com/FabricMC/fabric-example-mod/blob/26.3/gradle.properties) · [Build mẫu Fabric 26.3](https://github.com/FabricMC/fabric-example-mod/blob/26.3/build.gradle) · [Fabric API 0.167.0+26.3](https://github.com/FabricMC/fabric-api/releases/tag/0.167.0%2B26.3)

## Cài mới hoặc cập nhật từ bản trước

Bộ cài khuyến nghị gồm Minecraft Java 26.3, Fabric Loader 0.20.1, Java 25 64 bit và hai JAR trong thư mục `mods` của profile hoặc máy chủ:

- `kingdoms-of-minecraft-fabric-26.3-2.29.0.jar`
- `fabric-api-0.167.0+26.3.jar`

Fabric Loader 0.20.0 cũng được hỗ trợ. Fabric Loader 0.20.0 và 0.20.1 đã đi kèm MixinExtras 0.5.5.

Thoát client hoặc dừng server trước khi thay bản. Chuyển JAR Kingdoms cũ sang thư mục sao lưu bên ngoài `mods`. Với client dùng game directory riêng, mở **Installations → Edit → Game Directory** để tìm đúng thư mục. Với lần chạy đầu tiên, dùng một profile thử và chỉ cài hai JAR trên. Sau khi xác nhận khởi động thành công, thêm lại từng mod khác hoặc mở bản sao của thế giới đang chơi.

## Build trên Windows

1. Cài JDK 25. Đặt `JAVA_HOME` trỏ vào thư mục JDK, thêm `%JAVA_HOME%\bin` vào `PATH`, mở Command Prompt mới rồi chạy `java -version`.
2. Từ thư mục có `gradlew.bat`, chạy `build.bat` hoặc chạy trực tiếp lệnh dưới đây.

   ```bat
   gradlew.bat clean build --stacktrace
   ```

3. Khi build thành công, lấy `build\libs\kingdoms-of-minecraft-fabric-26.3-2.29.0.jar`. Trên Linux dùng `./gradlew clean build --stacktrace`. JAR của module `core` dùng cho phát triển. Tác vụ `verifyReleaseJar` trong build kiểm tra metadata, entrypoint, Mixin và tài nguyên của JAR phân phối.
4. Dùng `gradlew.bat -PcoreOnly :core:check` để chỉ chạy bộ kiểm thử Java độc lập. Sau khi có dependency, chạy `gradlew.bat runGameTest` để thử các kịch bản trong Minecraft. Xem [TEST_REPORT.md](TEST_REPORT.md) để phân biệt kết quả kiểm thử mô hình với kết quả chạy mod thật.

## Fabric Dedicated Server

1. Tạo thư mục riêng, ví dụ `C:\Minecraft\KingdomsFabric26.3`. Trên trang Fabric, chọn **Minecraft Version 26.3** và **Fabric Loader Version 0.20.1**, tải executable server launcher vào thư mục đó và đổi tên bản sao thành `fabric-server-launcher.jar`. [Trang tải Dedicated Server của Fabric](https://fabricmc.net/use/server/) · [Launcher Fabric 1.1.2 cho 26.3](https://meta.fabricmc.net/v2/versions/loader/26.3/0.20.1/1.1.2/server/jar)
2. Chép Fabric API 0.167.0+26.3 và JAR Kingdoms Fabric vào `mods`. Dùng bản ghi dành riêng cho 26.3 khi tải Fabric API. Tạo `run.bat` cạnh launcher.

   ```bat
   @echo off
   cd /d "%~dp0"
   java -Xms2G -Xmx4G -jar fabric-server-launcher.jar nogui
   ```

3. Chạy `run.bat` để Fabric chuẩn bị thư viện. Đọc Minecraft EULA. Đặt `eula=true` trong `eula.txt` nếu bạn chấp thuận.
4. Để thử localhost, đặt các giá trị sau trong `server.properties`.

   ```properties
   server-ip=127.0.0.1
   server-port=25565
   online-mode=true
   ```

5. Khởi động lại và kiểm tra dòng `Done`, phiên bản Minecraft, Fabric Loader và mod ID `kingdomsofmc` trong `logs\latest.log`. Từ console, dùng `stop` để dừng sạch và lưu dữ liệu.
6. Đối với LAN hoặc Internet, để trống `server-ip` và khởi động lại. Mở TCP 25565 trong phạm vi cần thiết, cấu hình chuyển tiếp cổng nếu hạ tầng yêu cầu, và để `online-mode=true`. Bật whitelist cho server riêng.

## Fabric Client và Singleplayer

1. Cài Fabric Loader 0.20.1 cho Minecraft Java 26.3 bằng installer chính thức. Chọn profile Fabric 26.3 trong Minecraft Launcher. Nếu profile dùng Java tùy chọn, đặt **Java Executable** về `javaw.exe` của Java 25 64 bit trong **Installations → Edit → More Options**. `java -version` ở Command Prompt kiểm tra Java của shell. Dùng **Java Executable** của profile để xác minh runtime của Minecraft. [Cài Fabric bằng Minecraft Launcher](https://docs.fabricmc.net/players/installing-fabric/windows)
2. Chép Fabric API và cùng phiên bản JAR Kingdoms vào thư mục `mods` của profile. Đường dẫn mặc định trên Windows là `%APPDATA%\.minecraft\mods`. Mod chứa texture và model của dân làng. Khởi động mod bằng profile Fabric, hoặc dùng server launcher ở mục trên.
3. Với Singleplayer, tạo thế giới thử hoặc mở một bản sao an toàn của thế giới cũ. Với Multiplayer, chọn **Multiplayer → Direct Connection**, nhập `localhost:25565`, IP LAN hoặc tên máy chủ công khai. Cài bản mod tương ứng trên client để xem mô hình dân làng và trạng thái đã đồng bộ.
4. Cầm Que Chỉ Huy có tên màu vàng và nhấp phải vào không khí để kiểm tra giao diện. Que được cấp một lần cho tài khoản trong thế giới sau khi cài bản này. Chế tạo thêm từ một gậy và một ngọc lục bảo nếu cần. [Luồng chơi bằng Que Chỉ Huy](README.md#que-chỉ-huy)

## Nâng cấp một thế giới đã tồn tại

1. Dùng `stop` để máy chủ cũ ghi mọi thay đổi. Sao lưu toàn bộ thư mục máy chủ, gồm thư mục theo giá trị `level-name` trong `server.properties`, cấu hình và các tệp mod. Với Singleplayer, thoát thế giới rồi sao lưu cả thư mục save.
2. Tạo một thư mục Fabric thử nghiệm, chép thế giới từ bản sao sang thư mục đó và đặt `level-name` đúng tên thư mục. Giữ cả thư mục dữ liệu vương quốc `kingdomsofmc` bên trong thế giới gồm `realms.dat`, `citizens.dat` và `work.dat` nếu có. Nếu server cũ lưu các dimension ở thư mục riêng, xác định cả ba dữ liệu Overworld, Nether và End trước khi ghép vào bố cục của save Minecraft Java. Giữ nguyên bản sao nguồn cho tới khi đã kiểm tra đủ các dimension.
3. Dùng các JAR dành cho Fabric 26.3 trong thư mục `mods` của bản thử nghiệm. Chuyển các thiết lập cũ sang cấu hình Fabric theo khóa tương ứng sau khi tệp JSON được tạo. Soát các mod khác từng đăng ký block, item hoặc thực thể tùy chỉnh trong save trước lần mở đầu tiên. Cần có bản Fabric tương thích hoặc kế hoạch chuyển dữ liệu riêng cho những mod đó.
4. Khởi động bản thử nghiệm với tài khoản chủ và một tài khoản khách. Vào khu vực cũ rồi mở **Territory**, **Population**, **Ranks and badges** và **Resources**. Kiểm tra quyền vào, các chunk đã nhận, hồ sơ dân cư, quan hệ gia đình, trang bị và kho. Kiểm tra cả End và Nether nếu đã dùng. Nếu thế giới cũ từng lấy UUID người chơi qua cấu hình xác thực hoặc proxy khác, đối chiếu UUID chủ vương quốc trước khi xác nhận quyền sở hữu.
5. Dùng `stop` và khởi động lại bản thử để kiểm tra dữ liệu đã ghi. Dữ liệu lãnh thổ, huy hiệu và thẻ khách mới nằm trong `kingdomsofmc/territory.dat` và cổng nằm trong dữ liệu Overworld. Khi cần, hệ thống tạo `.pre-territory.bak` bên cạnh các tệp mod cũ. Các chunk cũ tiếp tục dùng quyền sở hữu đã lưu. Giữ bản sao đầy đủ để trở về phiên bản cũ.

[Báo cáo chuyển đổi dữ liệu](MIGRATION_REPORT.md)

Khi đọc bản lưu cũ, vật phẩm Xích Sắt của mod (`kingdomsofmc:iron_chain`) chuyển sang Dây Xích (`kingdomsofmc:chain_rope`) cùng số lượng và dữ liệu vật phẩm. Golem đã thuộc vương quốc giữ UUID khi nhận dạng Warden. [Dây Xích và Warden Golem](README.md#dẫn-dân-làng-và-golem-bằng-dây-xích)

Cổng còn tồn tại khi nâng cấp giữ vị trí và chế độ vận hành. Lối qua cổng từng bị phá vẫn để trống. Với cổng lắp từ bộ cổng, máy chủ dừng cơ cấu nếu phát hiện cánh thiếu block hoặc lối nâng bị vướng.

Khi thành lập vương quốc, chọn góc thứ hai để bắt đầu san ngay sau khi vùng qua kiểm tra quyền, giới hạn thế giới và chồng lấn lãnh thổ. Chọn phạm vi và cao độ với lưu ý rằng quá trình này dọn cả công trình và chất lỏng trên mặt nền. Các thay đổi dưới mặt cỏ giới hạn ở bốn lớp đất trực tiếp bên dưới. Máy chủ lưu vị trí đang xử lý để tiếp tục sau khi khởi động lại. Khi nâng cấp, máy chủ chỉ tiếp tục các lượt san đang dở. [Thành lập và quản lý lãnh thổ](README.md#thành-lập-và-quản-lý-lãnh-thổ)

## Sinh làng và vương quốc

Làng Vanilla sinh theo cấu trúc Minecraft gốc trong các chunk mới. Vương quốc NPC có bộ cấu trúc riêng `kingdomsofmc:kingdoms` và giữ mặt bằng 128 × 128 block. Khi có quyền chạy lệnh, dùng `/locate structure #kingdomsofmc:kingdom` để tìm vương quốc gần nhất hoặc chọn mã theo vùng.

| Vùng | Mã cấu trúc |
|---|---|
| Đồng bằng và đồng cỏ | `kingdomsofmc:kingdom_plains` |
| Sa mạc | `kingdomsofmc:kingdom_desert` |
| Rừng taiga | `kingdomsofmc:kingdom_taiga` |
| Vùng tuyết | `kingdomsofmc:kingdom_snowy` |
| Savanna | `kingdomsofmc:kingdom_savanna` |
| Đầm lầy và đầm lầy ngập mặn | `kingdomsofmc:kingdom_swamp` |
| Rừng rậm, rừng rậm thưa và rừng tre | `kingdomsofmc:kingdom_jungle` |

Đặt `kingdom.generateKingdoms` thành `false` để dừng sinh vương quốc NPC ở chunk mới. Khi khóa này vắng mặt, cấu hình cũ dùng giá trị `kingdom.replaceVanillaVillages` làm mặc định cho sinh vương quốc. Làng Vanilla luôn dùng bộ sinh gốc. Vương quốc và làng đã sinh tiếp tục được đọc theo dữ liệu lưu của chúng.

Lưới ứng viên vương quốc có `citySpacingChunks` mặc định 28. Bộ sinh loại các điểm gần ứng viên làng Vanilla, dùng vùng đệm 128 block quanh mặt bằng và tính cả đường dẫn tới cổng phía nam.

## Quản trị khu định cư

Sao lưu thế giới trước khi đặt hoặc nâng cấp khu định cư. Vào game với quyền quản trị. Hai lệnh đặt công trình trước tiên khảo sát và in tọa độ vùng sẽ sử dụng. Kiểm tra kết quả rồi dùng `/kingdom admin confirm` trong 60 giây theo thời gian máy chủ.

| Lệnh | Công dụng |
|---|---|
| `/kingdom debug` | Xem số vương quốc, hồ sơ NPC và phiên bản trạng thái lãnh thổ. |
| `/kingdom castle place` | Đặt mẫu lâu đài xác sống gần vị trí quản trị viên trong game nếu bật sinh lâu đài. Cần nền phẳng, mặt bằng 15 × 15 block, chiều cao trống 8 block và chunk đang tải. |
| `/kingdom admin spawn_castle <x> <y> <z> <province>` | Khảo sát vị trí một khu định cư đầy đủ, mặt bằng 61 × 61 block. |
| `/kingdom admin upgrade_village <x> <y> <z> <province>` | Đứng trong làng Vanilla cũ đang tải để khảo sát. Đặt thành lũy nhỏ 25 × 19 block, cao tối đa 18 block, ở địa điểm trống. Dân làng cũ được nhận vào vương quốc với UUID hiện có và nhà cũ được giữ lại. |
| `/kingdom admin confirm` | Xác nhận khảo sát hiện tại trước khi hết thời gian. Máy chủ kiểm tra lại khu đất và đối tượng. |
| `/kingdom admin inspect` | Xem tình trạng khu định cư và Iron Golem ở gần. |
| `/kingdom admin spawn_king` | Bổ nhiệm vị vua đầu tiên cho khu định cư chưa từng có vua. |
| `/kingdom admin appoint_heir` | Chọn dân làng ở gần làm người kế vị khi ngai vàng trống và đủ điều kiện. |
| `/kingdom admin spawn_golem` | Bổ sung golem vương quốc cho khu định cư có chủ và đủ 36 đơn vị sắt trong kho. |

### Lệnh gameplay đã bỏ

Lệnh `/kingdom admin repair_golem` được thay bằng **Iron Golem → Yêu cầu sửa** trong Que Chỉ Huy. Việc tạo vương quốc, nhận đất, tuyển dân, điều quân, xây dựng và mở kho dùng Que Chỉ Huy.

`<province>` nhận `plains`, `desert`, `taiga`, `snow`, `savanna`, `swamp` hoặc `jungle`. Tọa độ cách người quản trị tối đa 128 block. Các chunk trong vùng phải đang tải, nằm trong giới hạn thế giới và chưa thuộc vương quốc nào. Khoảng không xây dựng phải trống cả block lẫn thực thể. Lớp ngay dưới sàn mới phải phẳng, đặc và khô. Tọa độ Y của lệnh nằm một block trên cao độ sàn mới. Đọc giới hạn tuyệt đối của vùng từ bản khảo sát trước khi xác nhận.

Khi nâng cấp làng cũ, vẫn đứng trong làng đó lúc xác nhận. Nếu danh sách UUID dân làng hoặc tình trạng địa điểm đã đổi, sửa điều kiện và khảo sát lại. Với vương quốc tự sinh, hãy khám phá các chunk mới. Làng trong các chunk cũ vẫn còn.

## Điểm làm việc

Chỉ định giường cho cư dân trước khi chọn nghề qua Que Chỉ Huy. Các nghề dùng xưởng cần hoàn thành công trình tương ứng. Cư dân đã nhận nghề thợ xây tiếp tục nhận việc khi chưa có xưởng hoặc khi giường được chỉ định đã mất. Chỉ có tối đa hai thợ xây mỗi vương quốc.

| Công việc | Công trình và nguồn vật tư |
|---|---|
| Thợ xây | Mở **Xây dựng** bằng Que Chỉ Huy, chọn bản thiết kế, chọn vị trí và xác nhận. Khi có thợ rảnh trong cùng chiều không gian, đủ vật liệu theo nhóm và đủ thức ăn để bắt đầu, máy chủ giữ thợ cùng vật liệu cho công trình. Xem giai đoạn và nguyên nhân chờ trong danh sách công trình. |
| Thợ mỏ | Hoàn thành **Mỏ Khai Thác**. Cho cúp và thức ăn vào kho chung. Mỏ có lối xuống và trạm khai thác ở độ sâu 20 block. |
| Nông dân và tiều phu | Hoàn thành nông trại hoặc xưởng gỗ tương ứng. Bổ sung hạt giống, cây giống và công cụ cần thiết. |
| Thợ rèn, thợ mộc, đầu bếp và các nghề chế biến | Hoàn thành xưởng tương ứng và đưa nguyên liệu thực vào kho chung. |
| Chiến binh | Hoàn thành doanh trại, sau đó chọn nghề **Chiến binh**. Cấp trang bị trực tiếp bằng thao tác nhấp phải. |

Nghề đã chọn được giữ cố định theo cư dân. Khi xưởng hỏng, sửa công trình để người làm nghề tiếp tục. Sản phẩm của thợ được chuyển về kho chung. Khối quặng trưng bày ở đáy mỏ biểu thị tài nguyên đang mở khóa. Quặng tự nhiên dùng quy tắc đào của Minecraft.

## Cấu hình

Đường dẫn mặc định là `config/kingdomsofmc.json` trong thư mục game của profile hoặc thư mục máy chủ. Tệp mặc định được ghi ở lần khởi động đầu tiên. Bản đi kèm dự án ở [config/kingdomsofmc.json](config/kingdomsofmc.json). Dừng Minecraft hoặc máy chủ trước khi sửa tệp rồi khởi động lại.

Client đọc `config/kingdomsofmc-client.json`. Các công tắc mặc định bật gồm `replaceVanillaModel`, `independentArms`, `enableGender`, `biomeAppearance`, `enableProfessionVariants` và `enableMilitary`. Tệp cũ dùng `enableBiomeVariants` vẫn được đọc khi thiếu `biomeAppearance`. Khởi động lại client sau khi chỉnh.

| Nhóm | Các khóa điều chỉnh |
|---|---|
| `zombie` | `tacticsEnabled` mặc định bật, cho Zombie thường phối hợp theo nhóm. `nightSpawnMultiplier` mặc định 1,5, nhận từ 0 đến 4. Giá trị 1 dùng quy mô nhóm Vanilla. Giá trị 0 tắt sinh tự nhiên của Zombie thường. Máy chủ vẫn áp dụng giới hạn quái vật của Minecraft. Các cấu hình trang bị xác sống cũ không còn được đọc. |
| `weapons` | `unbreakable` và `restoreExistingDurability` mặc định bật. `includeModdedWeapons` áp dụng cho vũ khí mod khác có tag phù hợp, gồm `#kingdomsofmc:weapons` và `#c:weapons`. `unbreakableArmor` và `unbreakableNonWeaponTools` mặc định tắt. |
| `enchantments` | `disableMending`, `removeExistingMending`, `disableMendingTrades`, `disableMendingLoot` đều mặc định bật. Khóa registry của Mending được giữ để dữ liệu thế giới cũ vẫn đọc được. Khi lọc, các enchant hợp lệ khác được giữ. Ưu đãi sách chỉ có Mending có thể được đổi sang Protection. |
| `naturalKingdomLoot` | `rareChanceMultiplier` và `rareQuantityMultiplier` mặc định 1, nhận từ 0 đến 4. `maximumEnchantChance` mặc định 0,35, nhận từ 0 đến 1. Các khóa này chỉ áp dụng cho lần sinh vật phẩm của rương tự sinh. |
| `villager` | `adultHeight` mặc định 1,85 block, nhận 1,80–1,90. `showName` và `generatePersonalName` mặc định tắt. Các khóa `enableFamily`, `enableRecruitment`, `enableMilitary`, `trainingTicks` và `activeSoldiersPerRealm` tiếp tục áp dụng. |
| `kingdom` | `generateKingdoms` điều khiển sinh vương quốc NPC độc lập ở chunk mới. `citySpacingChunks` điều chỉnh khoảng cách lưới ứng viên. `generateCastles`, `generateKing`, `generateCityWalls`, `generateResidentialArea`, `generateProfessionBuildings`, `generateBlacksmith`, `generateMilitaryDistrict` và `biomeSpecificArchitecture` điều khiển khu định cư. `scale`, `civilianCap`, `guardCap` và `golemCap` điều chỉnh quy mô. Các khóa `enableCastles`, `enableTerritoryCapture`, `enableAutomaticConstruction` và `enableWar` tiếp tục áp dụng. |
| `military` | `minimumArmorTier`, `forceFullArmor`, `forceMaxEnchantments`, `civilianArmor`, `royalGuardEnabled` và `patrolEnabled` điều chỉnh trang bị và phòng thủ. |
| `ironGolem` | `enabled` cùng các khóa về máu, giáp, sát thương, tốc độ và tầm phát hiện. Ba công tắc kỹ năng là `earthquakeEnabled`, `ironChargeEnabled` và `guardianModeEnabled`. `retreatHealthPercent`, `returnToCombatHealthPercent`, `autoRepairEnabled`, `repairHealthPerIronIngot`, `repairIntervalSeconds` và `repairRequiresResources` điều chỉnh chu kỳ sửa. `friendlyFire` và `allowSkillBlockDestruction` mặc định tắt. |
| `territory` | `maxTerritoriesPerRealm` mặc định 24 (1–64). `maxSideLength` mặc định 512 block (16–1.024). `maxTotalArea` mặc định 1.048.576 block² (256–4.194.304). Các giới hạn chọn vùng của người chơi độc lập với hồ sơ thành tự sinh. |
| `gates` | `guardsPerGate` mặc định 2 (2–8), `threatRadius` mặc định 12 block (4–24), `closeWhenThreatened` mặc định bật. |
| `borderProtection` | `preventNaturalHostileSpawns` vẫn điều khiển quái vật sinh tự nhiên. `protectAssets` trong tệp cấu hình cũ được bỏ qua. |
| `borderDefense` | `detectionRange` mặc định 10 block (2–32), `chaseRange` mặc định 32 block (12–64). |
| `undergroundTerrain` | Ngưỡng khảo sát công trình có tầng hầm hoặc đường hầm. `maxCavityCells` mặc định 32 và `maxWaterCells` mặc định 4, đều nhận từ 0 đến 4.096 ô. `minimumFloorThickness` mặc định 2 block (1–8). `floorProbeDepth` mặc định 8 block (2–24), với độ sâu hiệu dụng ít nhất bằng độ dày nền yêu cầu. Tệp cấu hình cũ tự dùng giá trị mặc định cho khóa còn thiếu. |
| `kingdom.profiles` | Thành tự sinh mới rộng 128 × 128 block. Ba hồ sơ điều chỉnh `civilians`, `guards` và `golems`. Quân đồn trú tự sinh có ít nhất 80 lính và 8 Iron Golem. Thành đã lưu đọc bề rộng từ chính dữ liệu thành. |
| Sinh thành và kho báu | `kingdom.citySpacingChunks` mặc định 28 chunk cho ô lấy ứng viên. Hồ sơ 128 dùng cùng lưới ứng viên với mặc định 256 trước đây. `kingdom.cityMaxTerrainRelief` mặc định 22 block. `kingdom.royalTreasureChests` mặc định 8, nhận từ 6 đến 12 rương. |
| `recruitment` | `populationCap` điều chỉnh sức chứa. Mỗi lượt chiêu mộ có giá 10 Emerald. |
| `realmProgression` | `baseExperience` mặc định 45 điểm và `experienceStep` mặc định 30 điểm cho mỗi bậc chi phí. `resources.<tài_nguyên>` có `unlockLevel`, `amount` và `chance`. `level30YieldMultiplier` mặc định 1,5. |

## Xử lý lỗi

| Triệu chứng | Kiểm tra |
|---|---|
| `UnsupportedClassVersionError` | Chạy `where java` và `java -version` trong cửa sổ chạy server hoặc build. Kiểm tra JDK 25. |
| Loader báo thiếu dependency hoặc trùng mod | Kiểm tra Minecraft 26.3, Fabric Loader 0.20.0 hoặc 0.20.1 và Fabric API 0.167.0+26.3 trên chính profile hoặc thư mục server đó. Chỉ để một bản Kingdoms trong `mods`. |
| Gradle lỗi tải dependency | Đọc mã HTTP và máy chủ đầu tiên trong log. Build cần truy cập các nguồn chính thức của Fabric và Minecraft. |
| Client không thấy ngoại hình mới | Chọn đúng profile Fabric, kiểm tra mod ID `kingdomsofmc` ở client và thử với cùng phiên bản JAR trên server. |
| Que Chỉ Huy không mở giao diện | Kiểm tra cả server và client dùng 2.29.0, nhân vật đang cầm đúng Que Chỉ Huy và đang ở chế độ chơi cho phép tương tác. Chế tạo lại bằng gậy và ngọc lục bảo nếu que đã mất. |
| Không kết nối được localhost | Kiểm tra server đã khởi động, đang lắng nghe tại TCP 25565, đúng profile client và danh sách whitelist. |
| Log báo dữ liệu mod không đọc được | Dừng server thử nghiệm, lưu lại log và đối chiếu dữ liệu `kingdomsofmc` với bản sao lưu. |
| Launcher thoát với mã lỗi | Mở `logs/latest.log` và báo cáo mới nhất trong `crash-reports` nếu có. Ghi Minecraft, Loader, API và Java đang chạy cùng lỗi đầu tiên và chuỗi `Caused by`. |

Xem [BUILD_REPORT.md](BUILD_REPORT.md) để đối chiếu các cấu hình lỗi đã tái hiện và kết quả kiểm tra bản phát hành.
