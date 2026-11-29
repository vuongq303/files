# Báo cáo kiểm thử

| Hạng mục | Kết quả xác nhận |
|---|---|
| Forge MDK 26.2 | Mã nguồn công khai xác nhận JDK 25 và Gradle 9.5.0. Theo cách đánh phiên bản của Forge, commit `d389a62` nằm 5 commit sau tag `65.1`, tương ứng với 26.2–65.1.5. [MDK Forge](https://github.com/MinecraftForge/MinecraftForge/blob/26.2/mdk/build.gradle) · [Lịch sử phiên bản](https://github.com/MinecraftForge/MinecraftForge/compare/65.1...d389a628a1ff105987fcf60ebab2b3f3bd8815d2) |
| Tải dependency Minecraft/Forge | Đỗ với Maven Forge và endpoint manifest chính thức `piston-meta.mojang.com`. Trong môi trường đám mây, dùng manifest từ endpoint này trong cache Mavenizer và truyền proxy cùng CA hệ thống cho các tiến trình Java con. |
| Kiểm tra gói Bedrock | Đỗ. Trình đóng gói kiểm tra manifest, UUID, chuỗi dịch và asset. `unzip -t` kiểm tra đủ 12 tệp. Cả 8 PNG đều được giải mã bằng Pillow. Hai lần build cho nội dung giống nhau từng byte. |
| Gradle cho module `core` | Đỗ với Gradle Wrapper 9.5.0 và Temurin 25.0.5.1+2 bằng `./gradlew --offline --no-daemon -PcoreOnly :core:check`. |
| Kiểm thử mô hình vương quốc | Đỗ 4 kịch bản tự động trên Java 21 với bytecode đích 21. Bao gồm tên Unicode và quyền sở hữu, tài nguyên và độc quyền chunk, ngoại giao và chiếm đóng 600 tick, vòng lưu–nạp và kiểm tra sao lưu/dữ liệu lỗi. |
| Kiểm thử hồ sơ NPC | Đỗ 5 kịch bản tự động về trưởng thành, huấn luyện, quan hệ gia đình, sức chứa và lưu–nạp dữ liệu với bytecode đích 21. Kiểm tra mã kiểm toàn vẹn, sao lưu bản lưu trước và đồng hồ huấn luyện sau khi nạp lại. |
| Kiểm thử hai bản thiết kế | Đỗ kiểm tra định mức gỗ và đá, vị trí từng block trong vùng, lối vào và mái của nhà, gối đỡ trước thang và khoảng trống lên sàn của tháp. Chạy độc lập ngoài Minecraft. |
| JAR Forge | Đỗ với `./gradlew clean build` trên Linux, Gradle Wrapper 9.5.0, Temurin 25.0.5.1+2 và Forge 26.2–65.1.5. Xác minh tính toàn vẹn của `build/libs/kingdoms-of-minecraft-1.0.0.jar`, metadata Forge và 39 lớp đã biên dịch. Ba bộ kiểm thử core chạy trong cùng bản build. |
| Forge GameTest Server | Đỗ 2/2 với bộ kiểm thử tạm thời trên Forge 26.2–65.1.5. Máy chủ nạp mod và dữ liệu thế giới. Kịch bản lệnh kiểm tra tạo, đọc, nhận chunk và từ chối tạo vương quốc thứ hai. Kịch bản Zombie kiểm tra trang bị khi vào thế giới, tỉ lệ rơi của vũ khí cấp phát và kiếm dự phòng. |
| Dedicated Server phát hành | Forge nhận diện JAR và phiên bản mod. Chạy thế giới trên máy chủ phát hành còn cần người vận hành chấp thuận EULA. |
| Windows, Java Client hoặc Singleplayer | Chưa chạy. |
| Multiplayer Java–Java, Java–Bedrock | Chưa chạy. |
| Benchmark TPS/NPC | Chưa chạy. |

## Đo riêng tốc độ mô hình hồ sơ

Trên Linux với 5 vCPU Intel Xeon Platinum 8573C, chạy Temurin 25 với `-Xms128m -Xmx256m`. Mỗi tiến trình khởi tạo 2.048 hồ sơ, 512 trong số đó đang huấn luyện. Sau 1.000 lần làm nóng, đo 5.000 lần cập nhật cách nhau 20 tick mô phỏng. Khoảng dưới đây lấy từ bốn tiến trình JVM độc lập, bao gồm lần chạy lại bằng Gradle. Chạy lại bằng `./gradlew -PcoreOnly :core:benchmarkNpc`.

| Chỉ số cho mỗi lượt cập nhật | Kết quả |
|---|---:|
| Trung vị | 0,064–0,066 ms |
| Phân vị 95 | 0,100–0,141 ms |
| Lần chậm nhất | 2,102–4,069 ms |

Phép đo chỉ bao gồm cập nhật tuổi và tiến độ huấn luyện của module `core`. TPS, tìm đường, I/O thế giới và mạng vẫn cần được đo trên Forge.

## Phạm vi chức năng

| Nhóm chức năng | Trạng thái |
|---|---|
| Thành lập, giải tán vương quốc, kho tài nguyên, quyền sở hữu chunk | Có mô hình Java phía server. Xác nhận liên kết lệnh và thao tác trong Minecraft cần một server đã build. |
| Ngoại giao, chiến tranh và chiếm đóng | Mô hình miền cho tuyên chiến, hòa bình và quyền sở hữu. Các trận chiến, phản công và điều kiện đồn trú trong game chưa được kiểm thử. |
| Hồ sơ NPC, tuổi, kỹ năng và huấn luyện | Có mô hình dữ liệu và lịch huấn luyện trong Java. Xác nhận kết nối người chơi, NPC và thế giới cần chạy server. |
| Thiết kế lại mô hình dân làng, hoạt ảnh và trang phục | Chưa triển khai. |
| Dân số, gia đình, nghề nghiệp và AI lao động | Kiểm thử mô hình tuổi và quan hệ gia đình đã đỗ. Mã tích hợp có thu hoạch/trồng lại lúa mì và xây theo vùng chỉ định. Sinh con tự động và phần còn lại của 19 nghề chưa hoàn thành. |
| Chiêu mộ, hộ tống, tù binh, giải cứu | Luồng chiêu mộ thuộc MVP. Hệ thống tù binh và giải cứu chưa triển khai. |
| Xây dựng tự động, 18 loại blueprint, preview | Có mã tích hợp cho hai blueprint `hut` và `watchtower`, xây từng block trong khu vực đã nhận và tiêu hao tài nguyên. Tích hợp chưa chạy. Các blueprint còn lại, nâng cấp và preview chưa triển khai. |
| Đội hình, kỵ binh, công thành, chiến tranh NPC | Có mã tích hợp cho lính gác và bộ binh, mệnh lệnh cơ bản, dàn hàng và đánh cận chiến theo phe. Tích hợp chưa chạy. Kỵ binh, cung thủ, công thành và chiến tranh giữa vương quốc NPC chưa triển khai. |
| Zombie theo cấp, vương quốc Zombie, xâm lược | Có mã tích hợp trang bị kiếm hoặc rìu cho zombie thường, với tỉ lệ kiếm sắt có thể chỉnh. Tích hợp chưa chạy. Vương quốc Zombie, xâm lược và các binh chủng Zombie chưa triển khai. |
| Worldgen, lâu đài, thành phố và các vương quốc NPC | Chưa triển khai. |
| Lưu dữ liệu | Kiểm thử độc lập xác nhận lưu–nạp hồ sơ, vương quốc và bản sao lưu. Tích hợp ghi nền theo chu kỳ và khi dừng server có mã nguồn, chưa kiểm tra trong game. |
| Cấu hình | Có mã khai báo cấu hình server cho nhiệm vụ, quân đội, thời gian huấn luyện và trang bị zombie. Các tùy chọn tần suất worldgen và ngoại giao chưa triển khai. |
| Giới hạn xử lý | Có mã giới hạn số công việc/người lính, phạm vi và tần suất cập nhật. Chưa đo TPS hay bộ nhớ trong game. |
| Lệnh quản lý và giao diện | Có lớp lệnh chat phía server cho MVP. Java GUI tùy chỉnh, bản đồ, chiến báo và Bedrock Forms chưa triển khai. |
| Ngôn ngữ và tài nguyên Bedrock | Kiểm tra gói thành công. Hiển thị trong Bedrock và phát gói qua Geyser chưa kiểm thử. |
| Mapping riêng, kết nối xác thực Floodgate và đồng bộ Java–Bedrock | Chưa triển khai hoặc kiểm thử. |

## Kịch bản xác nhận trong game

Khi build Forge chạy thành công, kiểm tra trong một thế giới riêng để kết quả có thể lặp lại.

1. Chạy Dedicated Server Windows bằng `run.bat nogui`. Kết nối hai Java Client và sử dụng hai tài khoản khác nhau. Thử các lệnh với chủ vương quốc, người chơi khác và quản trị viên.
2. Tạo hai vương quốc, lần lượt chiêu mộ một NPC và chiếm chunk. Kiểm tra trường hợp người thứ hai nhắm cùng NPC hoặc chunk, đối thoại tại biên giới giữa hai dimension và các mức tài nguyên thiếu.
3. Tuyên chiến, bắt đầu kiểm soát chunk, rời khỏi vị trí giữa chừng và quay lại. Xác nhận thời gian tích lũy tuân theo điều kiện kiểm soát. Sau khi thử hòa bình, dừng bằng `stop` và khởi động lại để đối chiếu quyền sở hữu, dân số, tài nguyên và quan hệ.
4. Dùng Geyser đã xác nhận tương thích với phiên bản Java đích, mở cả hai client cùng lúc và đối chiếu tên, vị trí, trang bị, máu của cùng một NPC. Thử lệnh từ cả hai client và kiểm tra việc tải `.mcpack`. Ghi riêng phiên bản của từng client, Forge và Geyser.
5. Để đo hiệu năng, lấy mẫu thế giới chưa có NPC làm mốc, sau đó thử các tải NPC tăng dần. Báo cáo cấu hình CPU/RAM/JVM, số người chơi, số NPC thực sự hoạt động, khoảng thời gian đo, TPS và thời gian xử lý tick. Đo riêng NPC đang tìm đường và NPC ở ngoài phạm vi người chơi.
