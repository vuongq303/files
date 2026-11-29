# Cài đặt Kingdoms of Minecraft trên Youer 26.3

Đích triển khai là Youer chạy Minecraft Java 26.3, NeoForge 26.3.0.102 và JDK 25. Youer kết hợp API mod NeoForge với API plugin Paper/Purpur. Commit Youer `6fa4b23e` ghim đúng phiên bản NeoForge trong `gradle.properties`. Kiểm tra chính phiên bản trong log của JAR Youer bạn định chạy. [Mã nguồn Youer 26.3](https://github.com/MohistMC/Youer/tree/6fa4b23e3856934923f2b095eb10d2819768469b) · [Phiên bản Youer ghim](https://github.com/MohistMC/Youer/blob/6fa4b23e3856934923f2b095eb10d2819768469b/gradle.properties)

## Build mod trên Windows

1. Cài JDK 25 64 bit. Trỏ `JAVA_HOME` về thư mục JDK và thêm `%JAVA_HOME%\bin` vào `PATH`. Từ cửa sổ Command Prompt mới, kiểm tra `where java` và `java -version`.
2. Mở thư mục dự án và chạy `build.bat`. Bạn cũng có thể gọi `gradlew.bat clean build` khi chỉ cần build mod bằng Gradle.
3. Khi build thành công, lấy `build\libs\kingdoms-of-minecraft-neoforge-26.3-1.0.0.jar`. Xem [báo cáo kiểm thử](TEST_REPORT.md) để biết đầu ra đã xác nhận. JAR của module `core` là thư viện nội bộ.
4. Sau khi tải được dependency, chạy `gradlew.bat runGameTestServer` để thử lệnh vương quốc và trang bị Zombie trên NeoForge. Để chỉ kiểm thử mô hình Java, dùng `gradlew.bat -PcoreOnly :core:check`.

## Cài Youer Dedicated Server

1. Lấy Youer 26.3 build #994 từ kênh MohistMC chính thức. Metadata xác nhận build này dùng NeoForge 26.3.0.102. SHA-256 do MohistMC công bố là `4c53f14e85f47d3dcc8a1eccb360d2d7c527d2c721360cf3692f54ba4c3bf0a8`. Để tự build từ mã nguồn, Youer chạy lần lượt `gradlew.bat setup` và `gradlew.bat youerJar`. [Tải build #994](https://api.mohistmc.com/project/youer/26.3/builds/994/download) · [Metadata các bản build](https://api.mohistmc.com/project/youer/26.3/builds) · [Tác vụ xuất JAR](https://github.com/MohistMC/Youer/blob/6fa4b23e3856934923f2b095eb10d2819768469b/projects/youer/build.gradle)
2. Tạo thư mục server riêng như `C:\Minecraft\KingdomsServer`, đặt JAR launcher Youer vào đó và đổi tên bản sao thành `youer.jar`. Tạo `run.bat` trong cùng thư mục.

   ```bat
   @echo off
   cd /d "%~dp0"
   java -Xms2G -Xmx4G -jar youer.jar
   ```

3. Chạy `run.bat` để launcher chuẩn bị thư viện. Đọc Minecraft EULA và nhập `true` khi Youer hỏi nếu bạn chấp thuận. Nếu thiết lập qua tệp thay cho lời nhắc tương tác, Youer đọc `eula=true` trong `eula.txt`. [Trình khởi động Youer](https://github.com/MohistMC/Youer/blob/6fa4b23e3856934923f2b095eb10d2819768469b/youerlauncher/src/main/java/com/mohistmc/launcher/youer/action/Action.java)
4. Tạo thư mục `mods` trong thư mục server và chép JAR mod Kingdoms of Minecraft bản NeoForge vào đó. Gỡ JAR 26.2 khỏi thư mục `mods` khi chuyển phiên bản. Plugin Paper/Purpur nằm trong `plugins`.
5. Để thử chỉ trên máy chủ, đặt các giá trị sau trong `server.properties`.

   ```properties
   server-ip=127.0.0.1
   server-port=25565
   online-mode=true
   ```

6. Chạy lại `run.bat`. Kiểm tra log ghi Minecraft 26.3, NeoForge 26.3.0.102, mod `kingdomsofmc` và dòng `Done`. Dùng `stop` trong console để dừng server và ghi dữ liệu.
7. Để mở cho LAN hoặc Internet, đặt `server-ip=` và khởi động lại. Cho phép TCP 25565 qua tường lửa theo phạm vi cần thiết. Cấu hình chuyển tiếp TCP trên router nếu người chơi ngoài mạng LAN cần kết nối trực tiếp. Giữ `online-mode=true` và dùng whitelist cho server riêng.

## Java Edition và resource pack

Dùng Java Edition 26.3. Trong Minecraft Launcher, chọn profile 26.3 rồi chọn **Multiplayer → Direct Connection** và nhập `localhost:25565`, địa chỉ LAN hoặc địa chỉ công khai của server. Mod cơ sở dùng thực thể Vanilla và lệnh chat để người chơi có thể thử bằng client Vanilla. Xem [báo cáo](TEST_REPORT.md) để biết trạng thái kiểm thử handshake trên Youer.

Resource pack Java là tùy chọn. Chạy `python java-pack\package_pack.py`, chép `java-pack\build\kingdoms-java-resourcepack-26.3.zip` vào `%APPDATA%\.minecraft\resourcepacks` và bật trong **Options → Resource Packs**. Mod gốc vẫn dùng lệnh chat, vật phẩm, khối và thực thể Vanilla. Gói Java chỉ thay đổi cách hiển thị mẫu huy hiệu tùy chọn. Xem [mã và cách đóng gói](java-pack/README.md).

## Bedrock Edition qua Geyser

Dùng Geyser-NeoForge cho tuyến mod trên Youer. Chọn bản Geyser hỗ trợ Java 26.3 và phiên bản Bedrock của thiết bị thử nghiệm. Cần xác nhận bản Geyser này khởi động được với NeoForge 26.3.0.102 và Youer. [Phiên bản hỗ trợ](https://github.com/GeyserMC/Geyser#supported-versions) · [Geyser cho NeoForge](https://github.com/GeyserMC/GeyserWiki/blob/master/_includes/setup/instructions/geyser/selfhost/mod.md)

1. Đặt `Geyser-NeoForge.jar` chính thức vào `mods` của Youer. Khởi động server để tạo `config\Geyser-NeoForge\config.yml`, sau đó dừng server để cấu hình. Bắt đầu với xác thực Java online. Tài khoản dùng tuyến này cần quyền chơi Java Edition.

   ```yaml
   bedrock:
     port: 19132
     clone-remote-port: false
   java:
     auth-type: online
   gameplay:
     force-resource-packs: false
     enable-integrated-pack: false
   ```

   Với bộ cấu hình Geyser cũ, phần `remote` tương ứng với `java` và `force-resource-packs` nằm ở gốc. Chỉnh các khóa có trong cấu hình do bản Geyser của bạn sinh ra. [Cách Geyser chuyển cấu hình cũ](https://github.com/GeyserMC/Geyser/blob/1db6e739cbd958285ab96d0f35782de767c2612e/core/src/main/java/org/geysermc/geyser/configuration/ConfigMigrations.java)

2. Chỉ chuyển `java.auth-type` sang `floodgate` khi có bản Floodgate cho NeoForge tương thích với đúng môi trường và log cho thấy Geyser phát hiện mod `floodgate`. Mã Geyser-NeoForge kiểm tra NeoForge ModList và dùng khóa trong `config/floodgate`. Chưa xác minh được bản Floodgate-NeoForge cho tổ hợp Youer này. Giữ `online-mode=true` và giữ khóa Floodgate ở phía máy chủ. [Mã phát hiện Floodgate của Geyser-NeoForge](https://github.com/GeyserMC/Geyser/blob/master/bootstrap/mod/neoforge/src/main/java/org/geysermc/geyser/platform/neoforge/GeyserNeoForgePlatform.java)
3. Java 26.3 khớp với giao thức đích của Geyser hiện tại. Chỉ xem xét plugin ViaVersion nếu bản Geyser và backend bạn chọn cần chuyển đổi giao thức. Thử lại đăng nhập và khả năng tương thích trên Youer sau khi bổ sung. [ViaVersion](https://github.com/ViaVersion/ViaVersion#readme)
4. Chép `bedrock\build\kingdoms-bedrock-resourcepack.mcpack` vào thư mục `packs` cạnh `config.yml` của Geyser rồi khởi động lại server. Tạo lại gói từ thư mục gốc dự án bằng `python bedrock\package_pack.py`. Để thử client không nhận pack, tắt cả `gameplay.force-resource-packs` và `gameplay.enable-integrated-pack` nếu bản Geyser có khóa này. Pack tích hợp của Geyser có thể khiến việc chấp nhận pack trở thành bắt buộc. Thực thể Vanilla dùng ánh xạ có sẵn trong Geyser. [Geyser FAQ](https://geysermc.org/wiki/geyser/faq/) · [Trình tải pack](https://github.com/GeyserMC/Geyser/blob/1db6e739cbd958285ab96d0f35782de767c2612e/core/src/main/java/org/geysermc/geyser/registry/loader/ResourcePackLoader.java)
5. Trên Bedrock có hỗ trợ thêm server tùy chỉnh, chọn **Play → Servers → Add Server**, nhập IP của Youer và cổng UDP 19132. Khi mở qua Internet, cấu hình tường lửa và chuyển tiếp **UDP**. Khi chơi trên chính máy Windows đang chạy server, xem hướng dẫn loopback của Geyser nếu không kết nối được. [Khắc phục kết nối Geyser](https://geysermc.org/wiki/geyser/fixing-unable-to-connect-to-world/)
6. Kiểm tra bằng một Java Client và một Bedrock Client kết nối đồng thời. Đối chiếu lệnh, danh tính, NPC, vật phẩm, trang bị, trạng thái chiến đấu và dữ liệu sau khi kết nối lại. Đồng thời thử Bedrock từ chối pack để xác nhận lệnh chat và thực thể Vanilla vẫn hoạt động.

Nếu dùng tuyến plugin trên Youer cho một thử nghiệm riêng, ghép Geyser-Spigot với Floodgate-Spigot trong `plugins` và cấu hình tại `plugins/Geyser-Spigot`. Chạy một Geyser duy nhất cho mỗi cổng UDP. Tuyến plugin cũng cần kiểm thử khởi động và xác thực trên Youer. [Geyser cho Spigot](https://github.com/GeyserMC/GeyserWiki/blob/master/_includes/setup/instructions/geyser/selfhost/spigot.md) · [Floodgate cho Spigot](https://github.com/GeyserMC/GeyserWiki/blob/master/_includes/setup/instructions/floodgate/spigot.md)

### Bật huy hiệu tùy chọn

Chép [kingdomsofmc-geyser-mappings.json](bedrock/kingdomsofmc-geyser-mappings.json) vào `custom_mappings` cạnh cấu hình Geyser và bật `gameplay.enable-custom-content: true` (khóa cũ: `add-non-bedrock-items`). Khởi động lại Geyser và kiểm tra log tải mapping. Mapping chỉ khớp giấy có `minecraft:item_model=kingdomsofmc:realm_emblem`. [Geyser Custom Items](https://geysermc.org/wiki/geyser/custom-items/)

Khi các client của nhóm thử nghiệm đã bật pack, quản trị viên có thể tự nhận huy hiệu mẫu bằng lệnh sau.

```mcfunction
/give @s minecraft:paper[minecraft:item_model="kingdomsofmc:realm_emblem",minecraft:custom_name={translate:"item.kingdomsofmc.realm_emblem",fallback:"Kingdom Emblem",italic:false}]
```

Nếu một người dùng chơi không pack, ưu tiên giấy Vanilla có tên thay vì phát bản huy hiệu có mô hình riêng.

```mcfunction
/give @s minecraft:paper[minecraft:custom_name={text:"Kingdom Emblem",italic:false}]
```

## Plugin Youer

| Plugin | Kiểm tra trên server thử nghiệm |
|---|---|
| ViaVersion, ViaBackwards, ViaRewind | Cài phiên bản plugin ghi rõ hỗ trợ backend 26.3 theo tài liệu của từng dự án. ViaBackwards dùng cùng ViaVersion cho client cũ. Chỉ bật ViaRewind nếu cần phiên bản mà nó hỗ trợ. Thử đăng nhập và lệnh với client 26.3 trước, sau đó thử từng phiên bản cũ. |
| LuckPerms | Thử lệnh `/kingdom debug` với người chơi thường và người có quyền quản trị. Quyền chủ vương quốc được kiểm tra riêng trên server. |
| WorldEdit | Thử dùng WorldEdit bên cạnh khu được nhận và kiểm tra nhiệm vụ xây dựng khi có block do người chơi đặt. Mod kiểm tra chiều không gian, chunk và các sự kiện NeoForge khi đặt block. Cần kiểm thử khả năng chuyển sự kiện sang plugin Bukkit trên Youer. |
| EssentialsX | Kiểm tra log đăng ký lệnh và dùng lệnh sau khi dịch chuyển giữa thế giới. |
| Geyser và Floodgate | Kiểm tra kết nối cả hai client cùng lúc, UUID người chơi, lệnh và tương tác với cùng NPC. |

## Cấu hình và dữ liệu thế giới

Mod đăng ký cấu hình NeoForge loại LOCAL. Dùng `config/kingdomsofmc-server.toml` tại thư mục gốc của server. Có bản mẫu trong [config/kingdomsofmc-server.toml](config/kingdomsofmc-server.toml).

| Khóa | Mặc định | Công dụng |
|---|---:|---|
| `work` | `true` | Cho phép làm ruộng và xây dựng do người chơi giao. |
| `families` | `true` | Cho phép công dân lập gia đình và sinh con trong khu định cư. |
| `army` | `true` | Cho phép huấn luyện, mệnh lệnh quân sự và chiếm đóng. |
| `armedZombies` | `true` | Thêm trang bị cận chiến cho zombie thường. |
| `trainingTicks` | `600` | Thời gian huấn luyện, khoảng 30 giây tại 20 TPS. |
| `activeSoldiersPerRealm` | `8` | Giới hạn lính được xử lý cho mỗi vương quốc. |
| `ironZombieWeaponPercent` | `2` | Tỉ lệ kiếm sắt khi zombie được trang bị lần đầu, giới hạn 0–10%. |

Dùng một thế giới riêng để xác nhận bản 26.3. Dừng server trước khi sao lưu hoặc khôi phục. Thư mục `kingdomsofmc` trong thư mục thế giới chứa dữ liệu vương quốc, công dân và nhiệm vụ xây dựng. Quy trình chuyển thế giới thực từ 26.2 sang Youer 26.3 cần được kiểm tra trên bản sao trước.

## Xử lý lỗi

| Triệu chứng | Kiểm tra |
|---|---|
| `UnsupportedClassVersionError` | Chạy `where java` và `java -version` từ chính cửa sổ chạy server. Sửa đường dẫn để dùng JDK 25. |
| Mod không xuất hiện trong log | Kiểm tra `logs\latest.log`, hai phiên bản Minecraft/NeoForge và thư mục `mods` cạnh launcher Youer. |
| Gradle không tải được NeoForge | Kiểm tra máy chủ tải xuống và mã HTTP đầu tiên trong log. Thử lại sau khi quyền truy cập Maven NeoForge và thư viện Minecraft có hiệu lực. |
| Java không kết nối | Kiểm tra dòng `Done`, địa chỉ server, TCP 25565, whitelist và phiên bản client. |
| Geyser không nạp | Kiểm tra bản plugin tại `plugins`, lỗi startup của nền tảng hybrid và phiên bản giao thức trước khi thử tuyến Standalone. |
| Bedrock thấy server nhưng không đăng nhập | Xem lỗi xác thực ở cả Geyser và Youer. Kiểm tra biến thể đúng của Floodgate, phiên bản client và kết quả handshake. |
| Pack Bedrock không xuất hiện | Kiểm tra pack trong thư mục `packs` bên cạnh cấu hình Geyser. Khởi động lại và đọc log tải pack. Có thể mở `.mcpack` trực tiếp trong Bedrock để thử nhập gói. |
