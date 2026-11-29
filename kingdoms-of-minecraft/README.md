# Kingdoms of Minecraft

Kingdoms of Minecraft là dự án mod quản lý vương quốc cho Minecraft Java. Phiên bản 1.0.0 tập trung vào việc tạo vương quốc, chiêu mộ dân làng, quản lý kho và tranh chấp lãnh thổ. Máy chủ xử lý quyền và trạng thái trò chơi. Lệnh trong chat là giao diện quản lý.

- Mod ID `kingdomsofmc`
- Đích triển khai Youer 26.3 · NeoForge 26.3.0.102 · JDK 25
- Hướng dẫn build, cài Youer trên Windows và thử nghiệm Geyser trong [INSTALL.md](INSTALL.md)
- Tình trạng build và chạy thử trong [TEST_REPORT.md](TEST_REPORT.md)
- Thay đổi của phiên bản trong [CHANGELOG.md](CHANGELOG.md)

Dùng `build.bat` trên Windows hoặc `./gradlew clean build` trên Linux để tạo `build/libs/kingdoms-of-minecraft-neoforge-26.3-1.0.0.jar`. Xem [báo cáo kiểm thử](TEST_REPORT.md) để biết kết quả biên dịch, trạng thái kiểm thử Youer và thiết bị Bedrock. Bản JAR 26.2 có trong lịch sử Git. [Commit phát hành cũ](https://github.com/vuongq303/files/blob/3786105d7200730830b8a797ea64c86f25549706/kingdoms-of-minecraft/releases/kingdoms-of-minecraft-1.0.0.jar)

Mod cơ sở chạy logic trên máy chủ và dùng thực thể Vanilla. Gói tài nguyên Java và Bedrock là thành phần tùy chọn; người chơi vẫn dùng lệnh chat và tương tác Vanilla. Với Bedrock, bố trí Geyser theo hướng dẫn cài đặt và kiểm tra tương thích trên chính bản Youer đang chạy.

## Chơi thử

Thực hiện các lệnh này trên một máy chủ Youer đã xác nhận nạp được mod. Tạo hai tài khoản thử nghiệm để kiểm tra hành vi nhiều người chơi và quyền chủ vương quốc.

### Thành lập và chiêu mộ

1. Chạy `/kingdom create "VạnXuân"`. Mỗi tài khoản có thể lập một vương quốc. Tên dài 2–24 ký tự, gồm chữ và số. Dấu gạch nối hoặc gạch dưới có thể dùng ở giữa tên. Với tên tiếng Việt, đặt tên trong dấu nháy kép khi nhập lệnh.
2. Đứng trong chunk chưa có chủ và chạy `/kingdom claim`. Dùng `/kingdom territory` để xem dimension, tọa độ chunk và chủ sở hữu. Quyền sở hữu chunk được dùng cho các hệ thống của mod. Bảo vệ block toàn vùng khỏi người chơi khác chưa triển khai.
3. Cầm ngọc lục bảo ở tay chính, tới trong phạm vi 5 block và có tầm nhìn tới dân làng chưa thuộc vương quốc nào. Chạy `/kingdom recruit`. Lệnh chọn NPC hợp lệ gần nhất và trừ một viên ngọc lục bảo khi thành công.
4. Dùng `/kingdom citizen` để xem hồ sơ công dân gần nhất. Dùng `/kingdom release` để cho người đó rời vương quốc.

| Lệnh | Công dụng |
|---|---|
| `/kingdom info` | Xem tổng quan dân số, quân số và chunk. |
| `/kingdom population` | Xem tổng dân số và tối đa 20 tên công dân. |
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

Các thao tác cần chủ vương quốc được kiểm tra theo UUID người chơi. Lệnh quản trị spawn và reload chưa triển khai.

### Phát triển dân số

Tạo khu định cư trong chunk vương quốc, chuẩn bị giường trống có thể tiếp cận và giữ ít nhất sáu đơn vị lương thực trong kho. Khi chủ vương quốc ở gần hai công dân trưởng thành khỏe mạnh, cùng phe và tương thích, hệ thống có thể lập gia đình và sinh một dân làng con nếu xung quanh an toàn. Em bé được đưa vào dân số và lưu liên kết cha mẹ sau khi xuất hiện thành công. Chức năng này có thể tắt trong cấu hình server.

## Các phần của dự án

| Đường dẫn | Nội dung |
|---|---|
| `src/main` | Lớp tích hợp NeoForge, đăng ký lệnh và kết nối dữ liệu mod với thế giới. |
| `src/gameTest` | Hai bài kiểm tra chạy trên máy chủ NeoForge; JAR phát hành chỉ lấy lớp và tài nguyên của mod chính. |
| `core` | Mô hình vương quốc, tài nguyên, lãnh thổ, ngoại giao và hồ sơ NPC. Chạy được bộ kiểm thử riêng bằng Gradle. |
| `java-pack` | Gói tài nguyên tùy chọn cho Java 26.3. Xem [java-pack/README.md](java-pack/README.md). |
| `bedrock` | Gói tài nguyên tùy chọn cho Bedrock và mapping huy hiệu Geyser. Xem [bedrock/README.md](bedrock/README.md). |

## English overview

Kingdoms of Minecraft is a kingdom-management mod project targeting Youer for Minecraft Java 26.3 and NeoForge 26.3.0.102. The server mod uses Vanilla actors and chat commands, with optional visual resource packs. The independent Java core supports automated tests without a Minecraft runtime. See [INSTALL.md](INSTALL.md) for build and server setup, and [TEST_REPORT.md](TEST_REPORT.md) for verified outcomes and feature status.
