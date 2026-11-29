# Báo cáo kiểm thử

## Youer 26.3 và NeoForge 26.3.0.102

| Hạng mục | Kết quả xác nhận |
|---|---|
| Phiên bản đích | Mã nguồn Youer tại `6fa4b23e` ghim Minecraft 26.3, NeoForge 26.3.0.102 và Java 25. [Cấu hình build Youer](https://github.com/MohistMC/Youer/blob/6fa4b23e3856934923f2b095eb10d2819768469b/gradle.properties) |
| Toolchain Linux | Gradle Wrapper 9.8.1 khởi động bằng Temurin 25.0.5.1+2. |
| Mô hình Java | `./gradlew --offline --no-daemon -PcoreOnly :core:check` đỗ với Gradle 9.8.1: bốn kịch bản vương quốc, năm nhóm hồ sơ NPC và kiểm tra hai bản thiết kế. |
| JAR NeoForge | `./gradlew clean build` đỗ trên Linux với Gradle 9.8.1, Temurin 25.0.5.1+2 và NeoForge 26.3.0.102. JAR đầu ra có 41 lớp, metadata NeoForge đúng phiên bản đích và đã qua kiểm tra toàn vẹn ZIP. |
| NeoForge GameTest 26.3 | `./gradlew runGameTestServer` đỗ 2/2 trên NeoForge 26.3.0.102. Kiểm tra tạo, đọc, nhận chunk và giải thể vương quốc. Kiểm tra cấp vũ khí cho Zombie, giới hạn vật phẩm rơi và giữ nguyên vũ khí hợp lệ. |
| NeoForge Dedicated Server | Bản phát hành 26.3.0.102 nhận diện JAR Gradle là mod `kingdomsofmc` phiên bản 1.0.0. Lần chạy máy chủ phát hành dừng ở bước yêu cầu người vận hành chấp thuận EULA. |
| JAR Youer | API MohistMC xác nhận build #994 dùng NeoForge 26.3.0.102. URL tải chuyển hướng sang `mohistmc.com`, nơi proxy phiên này trả HTTP 403. Chưa khởi động Youer. [Metadata build Youer](https://api.mohistmc.com/project/youer/26.3/builds) |
| Dedicated Server Windows và Java Client 26.3 | Chưa chạy. |
| Gói Java 26.3 | Đỗ kiểm tra ZIP 7 tệp và build lặp lại giống từng byte. Dùng các lớp client Minecraft 26.3 chính thức để kiểm tra pack tương thích và giải mã định nghĩa vật phẩm cùng model. Trình phân tích vật phẩm Minecraft 26.3 cũng chấp nhận cú pháp lệnh cấp huy hiệu. Chưa mở giao diện client. |
| Gói Bedrock và mapping | Đỗ kiểm tra archive 13 tệp và build lặp lại giống từng byte. PNG giải mã được, 10 khóa dịch Anh/Việt khớp giữa hai pack và hình huy hiệu giống nhau. Định dạng và khóa mapping đã đối chiếu với mã nguồn trình đọc Geyser. Chưa chạy nạp mapping hoặc render trên client Bedrock. |
| Geyser, Floodgate và ViaVersion trên Youer | Đã kiểm tra tài liệu và mã cấu hình nguồn. Khả năng tải plugin, xác thực và Java–Bedrock trong cùng server chưa được kiểm thử. |
| TPS/NPC trong game | Chưa đo. Xem phép đo phần lõi bên dưới. |

SHA-256 của `kingdoms-of-minecraft-neoforge-26.3-1.0.0.jar` là `79d5e783fa24264bcff2688eab4f20abbaafa503fd298fa73041db50259e7279`. Báo cáo máy đọc của GameTest được ghi vào `run-gametest/kingdoms-game-tests.xml`.

## Bản 26.2 lưu cho lịch sử

Bản JAR 26.2 trong lịch sử Git được build trên Linux bằng Gradle Wrapper 9.5.0, Temurin 25.0.5.1+2 và Forge 26.2–65.1.5. Hai kịch bản GameTest của nhánh đó đã đỗ: lệnh tạo, đọc, nhận chunk và từ chối vương quốc thứ hai; trang bị zombie, giới hạn vật phẩm rơi và kiếm dự phòng. Kiểm tra ZIP của JAR lưu trữ đã đỗ. SHA-256 `e0e6ebd418c77f15c91caf1e504233d1dc440c21c4f5ae3346eacb77d9e241b8`. Các kết quả này chỉ áp dụng cho bản 26.2. [Commit phát hành cũ](https://github.com/vuongq303/files/blob/3786105d7200730830b8a797ea64c86f25549706/kingdoms-of-minecraft/releases/kingdoms-of-minecraft-1.0.0.jar)

## Đo riêng tốc độ mô hình hồ sơ

Trên Linux với 5 vCPU Intel Xeon Platinum 8573C, chạy Temurin 25 với `-Xms128m -Xmx256m`. Mỗi tiến trình khởi tạo 2.048 hồ sơ, 512 trong số đó đang huấn luyện. Sau 1.000 lần làm nóng, đo 5.000 lần cập nhật cách nhau 20 tick mô phỏng. Khoảng dưới đây lấy từ bốn tiến trình JVM độc lập, bao gồm lần chạy lại bằng Gradle. Chạy lại bằng `./gradlew -PcoreOnly :core:benchmarkNpc`.

| Chỉ số cho mỗi lượt cập nhật | Kết quả |
|---|---:|
| Trung vị | 0,064–0,066 ms |
| Phân vị 95 | 0,100–0,141 ms |
| Lần chậm nhất | 2,102–4,069 ms |

Phép đo chỉ bao gồm cập nhật tuổi và tiến độ huấn luyện của module `core`. TPS, tìm đường, I/O thế giới và mạng vẫn cần được đo trên Youer.

## Phạm vi chức năng

| Nhóm chức năng | Trạng thái |
|---|---|
| Thành lập, giải tán vương quốc, kho tài nguyên, quyền sở hữu chunk | Có mô hình Java phía server. Xác nhận liên kết lệnh và thao tác trong Minecraft cần một server đã build. |
| Ngoại giao, chiến tranh và chiếm đóng | Mô hình miền cho tuyên chiến, hòa bình và quyền sở hữu. Các trận chiến, phản công và điều kiện đồn trú trong game chưa được kiểm thử. |
| Hồ sơ NPC, tuổi, kỹ năng và huấn luyện | Có mô hình dữ liệu và lịch huấn luyện trong Java. Xác nhận kết nối người chơi, NPC và thế giới cần chạy server. |
| Thiết kế lại mô hình dân làng, hoạt ảnh và trang phục | Chưa triển khai. |
| Dân số, gia đình, nghề nghiệp và AI lao động | Kiểm thử mô hình tuổi và quan hệ gia đình đã đỗ. Có mã tích hợp sinh con cho công dân khi thỏa điều kiện và có giường, thu hoạch lúa mì và xây theo vùng chỉ định. Chưa thử trong Youer. Phần còn lại của 19 nghề chưa hoàn thành. |
| Chiêu mộ, hộ tống, tù binh, giải cứu | Luồng chiêu mộ thuộc MVP. Hệ thống tù binh và giải cứu chưa triển khai. |
| Xây dựng tự động, 18 loại blueprint, preview | Có mã tích hợp cho hai blueprint `hut` và `watchtower`, xây từng block trong khu vực đã nhận và tiêu hao tài nguyên. Tích hợp chưa chạy. Các blueprint còn lại, nâng cấp và preview chưa triển khai. |
| Đội hình, kỵ binh, công thành, chiến tranh NPC | Có mã tích hợp cho lính gác và bộ binh, mệnh lệnh cơ bản, dàn hàng và đánh cận chiến theo phe. Tích hợp chưa chạy. Kỵ binh, cung thủ, công thành và chiến tranh giữa vương quốc NPC chưa triển khai. |
| Zombie theo cấp, vương quốc Zombie, xâm lược | Có mã tích hợp trang bị kiếm hoặc rìu cho zombie thường, với tỉ lệ kiếm sắt có thể chỉnh. Tích hợp chưa chạy. Vương quốc Zombie, xâm lược và các binh chủng Zombie chưa triển khai. |
| Worldgen, lâu đài, thành phố và các vương quốc NPC | Chưa triển khai. |
| Lưu dữ liệu | Kiểm thử độc lập xác nhận lưu–nạp hồ sơ, vương quốc và bản sao lưu. Tích hợp ghi nền theo chu kỳ và khi dừng server có mã nguồn, chưa kiểm tra trong game. |
| Cấu hình | Có mã khai báo cấu hình server cho nhiệm vụ, quân đội, thời gian huấn luyện và trang bị zombie. Các tùy chọn tần suất worldgen và ngoại giao chưa triển khai. |
| Giới hạn xử lý | Có mã giới hạn số công việc/người lính, phạm vi và tần suất cập nhật. Chưa đo TPS hay bộ nhớ trong game. |
| Lệnh quản lý và giao diện | Có lớp lệnh chat phía server cho MVP. Java GUI tùy chỉnh, bản đồ, chiến báo và Bedrock Forms chưa triển khai. |
| Gói tài nguyên Java, Bedrock và mapping | Có hai gói tùy chọn và file ánh xạ huy hiệu mẫu. Tích hợp ánh xạ, hiển thị trong client và phát qua Geyser chưa kiểm thử. |
| Xác thực Floodgate và đồng bộ Java–Bedrock | Có hướng dẫn cài plugin yêu cầu thực nghiệm trên Youer. Chưa chạy hai client hoặc xác nhận đồng bộ. |
| Mô hình NPC thay thế, hoạt ảnh và giáp theo phe | Chưa triển khai. |

## Kịch bản xác nhận trong game

Khi đã có JAR NeoForge từ bản build thành công và máy chủ Youer đúng phiên bản, kiểm tra trong một thế giới riêng để kết quả có thể lặp lại.

1. Chạy Youer trên Windows bằng `run.bat`. Kết nối hai Java Client và sử dụng hai tài khoản khác nhau. Thử các lệnh với chủ vương quốc, người chơi khác và quản trị viên.
2. Tạo hai vương quốc, lần lượt chiêu mộ một NPC và chiếm chunk. Kiểm tra trường hợp người thứ hai nhắm cùng NPC hoặc chunk, quyền sở hữu ở hai dimension khác nhau và các mức tài nguyên thiếu.
3. Tuyên chiến, bắt đầu kiểm soát chunk, rời khỏi vị trí giữa chừng và quay lại. Xác nhận thời gian tích lũy tuân theo điều kiện kiểm soát. Sau khi thử hòa bình, dừng bằng `stop` và khởi động lại để đối chiếu quyền sở hữu, dân số, tài nguyên và quan hệ.
4. Dùng Geyser đã xác nhận tương thích với phiên bản Java đích, mở cả hai client cùng lúc và đối chiếu tên, vị trí, trang bị, máu của cùng một NPC. Thử lệnh từ cả hai client và kiểm tra việc tải `.mcpack`. Ghi riêng phiên bản của từng client, Youer, NeoForge, Geyser và Floodgate/ViaVersion nếu dùng.
5. Để đo hiệu năng, lấy mẫu thế giới chưa có NPC làm mốc, sau đó thử các tải NPC tăng dần. Báo cáo cấu hình CPU/RAM/JVM, số người chơi, số NPC thực sự hoạt động, khoảng thời gian đo, TPS và thời gian xử lý tick. Đo riêng NPC đang tìm đường và NPC ở ngoài phạm vi người chơi.
