# Cài đặt Kingdoms of Minecraft trên Windows

Phiên bản đích của dự án là Minecraft Java 26.2 và Forge 65.1.5. Dùng JDK 25 cho build và Dedicated Server. Forge MDK nhánh 26.2 sử dụng ForgeGradle 7 và Gradle 9.5.0. Xem [báo cáo kiểm thử](TEST_REPORT.md) để biết các bước đã được xác nhận và tình trạng JAR. [Forge 26.2 MDK](https://github.com/MinecraftForge/MinecraftForge/blob/26.2/mdk/build.gradle) · [Gradle Wrapper của Forge](https://github.com/MinecraftForge/MinecraftForge/blob/26.2/gradle/wrapper/gradle-wrapper.properties)

## Build từ mã nguồn

1. Cài JDK 25 64 bit. Trỏ `JAVA_HOME` về thư mục JDK, thêm `%JAVA_HOME%\bin` vào `PATH` và mở cửa sổ Command Prompt mới. Chạy `java -version` để kiểm tra phiên bản.
2. Chuyển đến thư mục dự án có `gradlew.bat` và chạy Gradle Wrapper.

   ```bat
   gradlew.bat clean build
   ```

3. Khi build thành công, lấy `kingdoms-of-minecraft-1.0.0.jar` trong `build\libs`. JAR của module `core` là thư viện mô hình dữ liệu. Forge cần JAR ở `build\libs` của dự án chính.
4. Trong môi trường giới hạn Internet, Gradle cần truy cập Maven Forge và máy chủ phân phối Minecraft của Mojang, gồm `launchermeta.mojang.com` cho manifest trình khởi chạy. Ở lần build đầu, Mavenizer 0.4.54 cũng dùng JDK 8 cho một công cụ nội bộ. Nếu tự động tải qua Foojay bị chặn, cài thêm JDK 8 và khai báo đường dẫn cài đặt bằng thuộc tính JVM `org.gradle.java.installations.paths` cho Mavenizer. Giữ `JAVA_HOME` trỏ về JDK 25. Dùng `gradlew.bat -PcoreOnly :core:check` để chạy riêng bộ kiểm thử mô hình miền.

## Dedicated Server

1. Tải installer 26.2–65.1.5 từ trang Forge và đặt vào một thư mục server riêng như `C:\Minecraft\KingdomsServer`. Chạy lệnh bên dưới từ thư mục đó. [Trang Forge 26.2](https://files.minecraftforge.net/net/minecraftforge/forge/index_26.2.html)

   ```bat
   java -jar forge-26.2-65.1.5-installer.jar --installServer
   ```

2. Chạy `run.bat nogui`. Đọc EULA của Minecraft và đặt `eula=true` trong `eula.txt` nếu chấp thuận.
3. Tạo `mods` trong thư mục server nếu cần. Sao chép JAR của mod vào đó.
4. Khi thử trên chính máy chạy server, đặt các giá trị sau trong `server.properties`.

   ```properties
   server-ip=127.0.0.1
   server-port=25565
   online-mode=true
   ```

5. Chạy lại `run.bat nogui`. Đợi dòng `Done` trong console và kiểm tra log Forge đã nhận mod `kingdomsofmc`. Dùng `stop` trong console khi cần dừng server để ghi dữ liệu thế giới.
6. Để mở cho LAN hoặc Internet, đặt lại `server-ip=` và khởi động lại. Cho phép TCP 25565 qua tường lửa Windows theo phạm vi cần thiết. Khi người chơi ngoài LAN kết nối trực tiếp, cấu hình chuyển tiếp cổng TCP 25565 trên router nếu hạ tầng yêu cầu. Giữ `online-mode=true` và dùng whitelist cho server riêng.

## Java Edition

Trong Minecraft Launcher, cài và chọn profile Forge 26.2–65.1.5. Khi thử với mod ở cả hai đầu, sao chép cùng bản JAR vào thư mục `mods` của profile Java. Thư mục mặc định trên Windows là `%APPDATA%\.minecraft\mods`. Mở **Multiplayer → Direct Connection** và nhập `localhost:25565`, địa chỉ LAN hoặc địa chỉ công khai của server tương ứng.

## Bedrock Edition qua Geyser

Quy trình dưới đây dành cho thử nghiệm. Tài liệu Geyser hiện liệt kê Java 26.3 và các bản Bedrock tương thích. Hãy xác nhận bản Geyser đã chọn và, nếu cần, bộ dịch phiên bản được Geyser hướng dẫn có thể kết nối tới 26.2. Đối với tuyến cần dịch giao thức xuống phiên bản cũ hơn, tài liệu Geyser mô tả ViaProxy và chế độ tài khoản Java đã xác thực. Kiểm tra cả quá trình đăng nhập Forge trước khi mở cho người chơi. Geyser phát hành bản mod cho NeoForge và Fabric. Với Forge, kiến trúc thử nghiệm của dự án dùng tiến trình Geyser Standalone riêng. [Phiên bản được Geyser hỗ trợ](https://github.com/GeyserMC/Geyser#supported-versions) · [Nền tảng Geyser](https://github.com/GeyserMC/Geyser/blob/master/settings.gradle.kts) · [Geyser qua ViaProxy](https://github.com/GeyserMC/GeyserWiki/blob/master/_includes/setup/instructions/geyser/selfhost/viaproxy.md)

1. Tải Geyser Standalone từ kênh chính thức. Chạy `java -jar Geyser-Standalone.jar` trong thư mục riêng để tạo `config.yml`. [Hướng dẫn Geyser](https://geysermc.org/wiki/geyser/setup/)
2. Sau khi kiểm tra khả năng tương thích giao thức, cấu hình server Java trên cùng máy và giữ xác thực trực tuyến.

   ```yaml
   bedrock:
     port: 19132
   remote:
     address: 127.0.0.1
     port: 25565
     auth-type: online
   ```

3. Tạo gói bằng `python bedrock\package_pack.py` từ gốc dự án. Chép `bedrock\build\kingdoms-bedrock-resourcepack.mcpack` vào thư mục `packs` cạnh `config.yml` của Geyser, rồi khởi động lại Geyser. Gói chứa tài nguyên gốc của dự án cho Bedrock. Thực thể Vanilla dùng ánh xạ có sẵn trong Geyser. [FAQ Geyser](https://geysermc.org/wiki/geyser/faq/) · [Trình tải pack của Geyser](https://github.com/GeyserMC/Geyser/blob/1db6e739cbd958285ab96d0f35782de767c2612e/core/src/main/java/org/geysermc/geyser/registry/loader/ResourcePackLoader.java)
4. Trên thiết bị Bedrock có hỗ trợ thêm server tùy chỉnh, vào **Play → Servers → Add Server**, nhập IP của Geyser và cổng UDP 19132. Với server online, cấu hình tường lửa và chuyển tiếp **UDP** tới Geyser. Windows Bedrock trên chính máy host có thể cần thiết lập loopback theo hướng dẫn Geyser. Tài khoản dùng `auth-type: online` cần quyền chơi Java Edition. [Khắc phục kết nối Geyser](https://geysermc.org/wiki/geyser/fixing-unable-to-connect-to-world/)
5. Khi thử đa nền tảng, kết nối đồng thời một Java Client và một Bedrock Client. Kiểm tra quyền lệnh, một villager cụ thể, vật phẩm, giáp, máu, hoạt động chiến đấu và dữ liệu sau khi cả hai kết nối lại. [Tài liệu xác thực Geyser](https://geysermc.org/wiki/geyser/understanding-the-config/)

Nếu cần người chơi sử dụng tài khoản Bedrock riêng, đánh giá Floodgate trên nền tảng cổng đăng nhập tương thích trước. Geyser Standalone yêu cầu Floodgate ở phía Java trong kiến trúc đó. Chỉ chuyển `remote.auth-type` sang `floodgate` sau khi thiết lập đầu xác thực tương ứng. Giữ `key.pem` riêng tư. [Hướng dẫn Floodgate](https://geysermc.org/wiki/floodgate/setup/)

## Xử lý lỗi

| Triệu chứng | Kiểm tra |
|---|---|
| `UnsupportedClassVersionError` | Chạy `where java` và `java -version` từ chính cửa sổ chạy server. Sửa đường dẫn để dùng Java 25. |
| Forge không nhận mod | Xem `logs\latest.log`, đối chiếu Minecraft 26.2, Forge 65.1.5 và JAR trong thư mục `mods` đang được server sử dụng. |
| Gradle không tải được Forge | Kiểm tra máy chủ tải xuống, HTTP status và quyền egress. Chạy lại sau khi quyền truy cập có hiệu lực. |
| Java không kết nối | Kiểm tra dòng `Done`, địa chỉ server, cổng TCP, whitelist, phiên bản client và phiên bản Forge. |
| Bedrock ping được nhưng đăng nhập lỗi | Xem log ở cả hai tiến trình. Kiểm tra Java protocol, kết nối tới remote server, Forge handshake và trạng thái xác thực. |
| Gói Bedrock không xuất hiện | Kiểm tra file nằm trong `packs` của tiến trình Geyser, khởi động lại và đọc log tải pack. Nếu cần, thử mở `.mcpack` trực tiếp trong Bedrock để kiểm tra nhập pack. |

## Cấu hình và dữ liệu thế giới

Forge đăng ký cấu hình loại server. Sau lần khởi động đầu tiên, kiểm tra `kingdomsofmc-server.toml` trong thư mục `serverconfig` của thế giới. Bạn cũng có thể dùng [tệp cấu hình mẫu](config/kingdomsofmc-server.toml) cho thế giới mới. Các cài đặt được khai báo trong mã gồm:

| Khóa | Mặc định | Công dụng |
|---|---:|---|
| `work` | `true` | Cho phép nhiệm vụ làm ruộng và xây dựng do người chơi giao. |
| `army` | `true` | Cho phép huấn luyện, mệnh lệnh quân sự và chiếm đóng. |
| `armedZombies` | `true` | Thêm trang bị cận chiến cho zombie thường. |
| `trainingTicks` | `600` | Thời gian huấn luyện, khoảng 30 giây tại 20 TPS. |
| `activeSoldiersPerRealm` | `8` | Giới hạn lính được xử lý cho mỗi vương quốc. |
| `ironZombieWeaponPercent` | `2` | Tỉ lệ kiếm sắt khi zombie được trang bị lần đầu, giới hạn 0–10%. |

Dừng server trước khi sao lưu hoặc khôi phục. Thư mục `kingdomsofmc` trong thư mục thế giới chứa dữ liệu vương quốc, công dân và nhiệm vụ xây dựng. Nếu log báo rằng dữ liệu không đọc được, lưu bản sao của toàn bộ thế giới hiện tại và khôi phục bản sao đã kiểm tra. Khởi động lại rồi kiểm tra dữ liệu và lệnh trước khi mở lại cho người chơi.
