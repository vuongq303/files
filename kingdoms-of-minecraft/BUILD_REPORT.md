# Báo cáo build và khởi động

## Fabric 2.29.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn thành 18 tác vụ trong 26 giây bằng Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. Các bộ kiểm thử `core`, tác vụ `verifyReleaseJar` và kiểm tra ZIP đều đạt. Gradle dùng phiên bản dự án để điền `fabric.mod.json` và đặt tên JAR. Máy chủ đọc phiên bản từ metadata Fabric khi gửi dòng chat.

JAR nặng 2.441.110 byte, SHA-256 `d664afadf60240ce81fddd8a18cc871a125b72c49d27968ac7f63ce48338c39b`. Yêu cầu Java 25, Fabric Loader từ 0.20.0 và Fabric API từ 0.167.0+26.3. [JAR 2.29.0](releases/kingdoms-of-minecraft-fabric-26.3-2.29.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.28.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn thành 18 tác vụ trong 29 giây bằng Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. Các bộ kiểm thử `core`, tác vụ `verifyReleaseJar` và kiểm tra ZIP đều đạt. Cả 358 tệp trong `assets/` và `data/` khớp từng byte với bản 2.27.0.

JAR nặng 2.404.309 byte, SHA-256 `55fc2cdebcbbd7de3bb6718ba91128dc8c426f3f94cbf491c49641db221e3b54`. Yêu cầu Java 25, Fabric Loader từ 0.20.0 và Fabric API từ 0.167.0+26.3. [JAR 2.28.0](releases/kingdoms-of-minecraft-fabric-26.3-2.28.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.27.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn thành 18 tác vụ trong 25 giây bằng Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. Ba bộ kiểm thử của module `core`, `verifyReleaseJar` và kiểm tra ZIP đều đạt. Trong số tài nguyên phát hành, 355 tệp khớp từng byte với 2.26.0. Gói cập nhật danh sách khối leo được và thêm hai cấu hình hiển thị cho thang, điểm tựa tạm.

JAR nặng 2.372.408 byte, SHA-256 `c3a0ee607eee67fd9684b2f4f248d440c0e031e91768aeb29087f4a2503f094c`. Yêu cầu Java 25, Fabric Loader từ 0.20.0 và Fabric API từ 0.167.0+26.3. [JAR 2.27.0](releases/kingdoms-of-minecraft-fabric-26.3-2.27.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.26.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 27 giây với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. Các kiểm thử Java và tác vụ `verifyReleaseJar` đều đạt. Cả 356 tệp trong `assets/` và `data/` khớp từng byte với 2.25.0.

JAR nặng 2.327.623 byte, SHA-256 `5e5ec21d8bb36ffbc01ce009cb6a94839bce519438959cc5cb6eba36b58fe88e`. Dùng Java 25, Fabric Loader từ 0.20.0 và Fabric API từ 0.167.0+26.3. [JAR 2.26.0](releases/kingdoms-of-minecraft-fabric-26.3-2.26.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.25.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 34 giây với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. `verifyReleaseJar` cùng ba bộ kiểm thử của module `core` đều đạt. Kiểm tra ZIP xác nhận 356 tệp trong `assets/` và `data/` khớp từng byte với 2.24.0. Gói có 851 khóa trong mỗi tệp của 13 ngôn ngữ.

JAR nặng 2.312.986 byte. SHA-256 là `381394af2a670b00ece35008d4a54cc2d8b4bf3f0f4e5ce399d4dcbc59395f5d`. Minecraft 26.3 dùng Fabric Loader từ 0.20.0, Fabric API từ 0.167.0+26.3 và Java 25. [JAR 2.25.0](releases/kingdoms-of-minecraft-fabric-26.3-2.25.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.24.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 41 giây với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. `verifyReleaseJar` kiểm tra lớp điều hướng, lớp tháo dỡ và tài nguyên giàn giáo tạm. Kiểm tra gói xác nhận đủ 851 khóa trong 13 tệp ngôn ngữ. Có 341 tài nguyên, gồm toàn bộ dữ liệu công trình, thế giới và loot, khớp từng byte với 2.23.0.

JAR nặng 2.303.695 byte. SHA-256 là `b2e7001f618ceac10d2fb35674994607f66151bc50f8715a474cb5362555ea33`. [JAR 2.24.0](releases/kingdoms-of-minecraft-fabric-26.3-2.24.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.23.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 1 phút 53 giây với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. `verifyReleaseJar` kiểm tra metadata Fabric, tài nguyên búa và các khóa dịch của luồng huy động.

JAR nặng 2.252.429 byte. SHA-256 là `861e333c399ed96f60c3eef37a649817d3dc175335504cdb18ce49e2141a4a0d`. Các bản dịch có cùng 850 khóa trong 13 ngôn ngữ. Đối chiếu với 2.22.0 cho thấy 342 tài nguyên trò chơi khớp từng byte. [JAR 2.23.0](releases/kingdoms-of-minecraft-fabric-26.3-2.23.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.22.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 1 phút 13 giây với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. `verifyReleaseJar` kiểm tra lớp thanh toán, model búa và bản dịch.

JAR nặng 2.229.664 byte. SHA-256 là `13908e19dd8d8a481e65d915e33ed7e18a5eb6695b2daaf63b8b3a4434c1e8f3`. Gói có 43 tên nhóm nguyên liệu trong mỗi bản dịch thuộc 13 ngôn ngữ. Đối chiếu với 2.21.0 cho thấy 342 tài nguyên trò chơi khớp từng byte. [JAR 2.22.0](releases/kingdoms-of-minecraft-fabric-26.3-2.22.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.21.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 54 giây với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. Tác vụ `verifyReleaseJar` kiểm tra tài nguyên búa, metadata Fabric và bản dịch.

JAR nặng 2.207.049 byte. SHA-256 là `9d0d32ce57788fb4a72f23ceb920b270708cc50dc552630e3742446d1d690f32`. So với 2.20.0, 342 tài nguyên trò chơi khớp từng byte. Các tài nguyên thay đổi gồm model, texture búa thợ xây và 13 tệp dịch. [JAR 2.21.0](releases/kingdoms-of-minecraft-fabric-26.3-2.21.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.20.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 46 giây với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. Tác vụ `verifyReleaseJar` kiểm tra lớp quản lý, gói cập nhật nguyên liệu, tài nguyên và khóa dịch của luồng xây dựng.

JAR nặng 2.199.556 byte. SHA-256 là `da48478f967bdb2742607257757965140cb3523d9143d33a300131a6bb225f2d`. Có 13 tệp dịch với cùng 796 khóa. Đối chiếu với 2.19.1 cho thấy 344 mục dữ liệu và tài nguyên ngoài bản dịch khớp từng byte. [JAR 2.20.0](releases/kingdoms-of-minecraft-fabric-26.3-2.20.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.19.1 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 36 giây với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. `verifyReleaseJar` kiểm tra metadata, điểm nạp Fabric mod và bản dịch của luồng chiêu mộ trực tiếp.

JAR nặng 2.180.237 byte. SHA-256 là `5f665b724b3824e08c4001dd9274aad3dd27487a7179c6b805d989bb9230fa59`. ZIP có 13 tệp dịch với cùng 795 khóa. Đối chiếu với 2.19.0 cho thấy 344 mục tài nguyên đồ họa và dữ liệu gameplay khớp từng byte. [JAR 2.19.1](releases/kingdoms-of-minecraft-fabric-26.3-2.19.1.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.19.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 46 giây. Môi trường dùng Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. `verifyReleaseJar` xác nhận lớp cấp vương quốc, kho chung, mẫu quặng, phụ kiện nghề cùng metadata và bản dịch Fabric. Gradle ghi cảnh báo về API đã cũ và khả năng tương thích Gradle 10.

JAR nặng 2.200.164 byte, SHA-256 `d44982e6b0bbd017f0d5781a0d02c8376914f5fb9f0f27c27892bbd35b15312e`. ZIP có 13 tệp dịch cùng 830 khóa. Đối chiếu 146 mục structure, world generation, loot và hình ảnh Warden với 2.18.0 cho kết quả trùng từng byte. [JAR 2.19.0](releases/kingdoms-of-minecraft-fabric-26.3-2.19.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.18.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 34 giây với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. `verifyReleaseJar` kiểm tra lớp san nền, Mixin xử lý dòng chảy và khóa dịch phần trăm, cùng metadata và tài nguyên của mod. Gradle ghi cảnh báo về API cũ và khả năng tương thích Gradle 10.

JAR nặng 2.138.387 byte. SHA-256 là `df974903318be2371e0e71ba5f8b0da15a7485237d6474d1b57926aa3fea7f6c`. Kiểm tra ZIP xác nhận 324 tệp kiến trúc, sinh thế giới, loot và tài nguyên hiển thị khớp từng byte với 2.17.0. Cả 13 tệp ngôn ngữ có cùng 794 khóa. [JAR 2.18.0](releases/kingdoms-of-minecraft-fabric-26.3-2.18.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.17.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 36 giây với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. `verifyReleaseJar` kiểm tra entrypoint, Mixin, mô hình Warden, tệp loot, lớp âm thanh quân đội và khóa dịch của luồng chiếm đóng. Gradle ghi cảnh báo về API cũ và khả năng tương thích Gradle 10.

JAR nặng 2.140.625 byte, SHA-256 `5d1c23f9545f9594cc6a132abe9f91d9a4d6c14a206ff58782875859dc6c6808`. Đã kiểm tra cả 39 bảng loot tự sinh vừa cập nhật, 13 tệp ngôn ngữ với cùng 793 khóa và 147 mục kiến trúc, sinh thế giới và tài nguyên Warden giống từng byte với 2.16.0. [JAR 2.17.0](releases/kingdoms-of-minecraft-fabric-26.3-2.17.0.jar)

## Fabric 2.16.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 31 giây với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. `verifyReleaseJar` kiểm tra entrypoint, mixin, tài nguyên Warden, lớp san nền và các khóa giao diện mới. Gradle ghi cảnh báo về API cũ và khả năng tương thích Gradle 10.

JAR nặng 2.142.779 byte, SHA-256 `e7cb71701731cab686849f4a6b31fc36d32261c0d79d803ab3bb1915dab74a77`. Kiểm tra ZIP xác nhận 182 mục kiến trúc, loot, dữ liệu mô hình và gameplay Warden trùng từng byte với 2.15.0. 13 tệp ngôn ngữ có cùng 794 khóa. [JAR 2.16.0](releases/kingdoms-of-minecraft-fabric-26.3-2.16.0.jar)

## Fabric 2.15.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 26 giây với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. `verifyReleaseJar` kiểm tra tài nguyên và lớp hoạt ảnh nghề, hai nhãn hộ tống và cấu hình Fabric. Gradle ghi cảnh báo về API cũ và khả năng tương thích Gradle 10.

JAR nặng 2.134.582 byte, SHA-256 `d0b8c217fd5a0f2e40d6a526c5e1276c03807c92668b0e475e70e3602df0591c`. Đã đối chiếu 89 lớp và tài nguyên dựng công trình, cổng và mô hình Warden với 2.14.0. Cả 89 mục giống từng byte. 13 tệp ngôn ngữ có cùng 810 khóa. [JAR 2.15.0](releases/kingdoms-of-minecraft-fabric-26.3-2.15.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.14.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ với Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. `verifyReleaseJar` kiểm tra các tài nguyên Warden, sáu hoạt ảnh, công thức Dây Xích và các điểm nạp của Fabric.

JAR nặng 2.094.268 byte, SHA-256 `fa7cf0a9956d6e2c42278cccff52bb4161401ea329e29a1571b8c15ae3f4b02e`. Texture PNG trong JAR khớp từng byte với texture nhúng trong tệp Blockbench. Hình học đã đóng gói có 31 khớp, 1.782 mặt và 12.180 keyframe. 13 tệp dịch dùng chung 808 khóa. [JAR 2.14.0](releases/kingdoms-of-minecraft-fabric-26.3-2.14.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.13.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 34 giây. Môi trường build dùng Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. `verifyReleaseJar` kiểm tra metadata Fabric, lớp đầu vào, công thức và model, tài nguyên nghề nghiệp và toàn bộ khóa giao diện mới.

JAR nặng 1.908.006 byte. SHA-256 là `097f7c93ff8172df090964b37c35cc6de08fe811b7368242c9fa359a1b701bdf`. Đối chiếu ZIP với 2.12.0 cho thấy cả 142 mục kiểm tra thuộc template, lớp dựng kiến trúc và bộ thi công Blueprint khớp từng byte. Cả 13 tệp ngôn ngữ có cùng 807 khóa. [JAR 2.13.0](releases/kingdoms-of-minecraft-fabric-26.3-2.13.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.12.0 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ, gồm các ca lõi và kiểm tra JAR phát hành bằng `verifyReleaseJar`. Môi trường build dùng Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6.

JAR nặng 1.862.061 byte. SHA-256 là `3cab811c610e1509e3c24376b8775b29524221e946aedc7f4e002e9fa9f1d5cb`. Kiểm tra gói phát hành xác nhận công thức, model và lớp đồng bộ Xích Sắt, các điểm nạp mod máy chủ và máy khách, cùng bộ cấu trúc `kingdomsofmc:kingdoms` riêng cho bảy biome. Kho bản dịch chứa các khóa mới trong cả 13 tệp ngôn ngữ của mod. [JAR 2.12.0](releases/kingdoms-of-minecraft-fabric-26.3-2.12.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.11.1 cho Minecraft Java 26.3

`./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 27 giây, gồm kiểm thử lõi và `verifyReleaseJar`. Bản build dùng Eclipse Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6.

JAR phát hành nặng 1.816.634 byte. SHA-256 là `f6180975ba11566f68eb14570c5c60948dab4560e7e2f73d898377b48799cc04`. Fabric Dedicated Server độc lập dùng đúng JAR này và hoàn tất 98 GameTest. [JAR 2.11.1](releases/kingdoms-of-minecraft-fabric-26.3-2.11.1.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.11.0 cho Minecraft Java 26.3

Lệnh `./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 34 giây trên Linux, gồm kiểm thử lõi và `verifyReleaseJar`. Môi trường dùng Eclipse Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6.

`kingdoms-of-minecraft-fabric-26.3-2.11.0.jar` nặng 1.813.954 byte và có SHA-256 `4d15384ed37898688cb216eabf94b21e38655ce65b7d9e723f83b1619f3ce732`. ZIP và metadata xác nhận hai entrypoint, chín cấu hình Mixin, 386 lớp Java 25, 25 lớp lõi Java 21, 39 bảng loot rương và 13 tệp ngôn ngữ với 775 khóa mỗi tệp. Gói GameTest được đóng riêng. [JAR 2.11.0](releases/kingdoms-of-minecraft-fabric-26.3-2.11.0.jar) · [Kết quả kiểm thử](TEST_REPORT.md)

Máy khách và máy chủ dùng Java 25, Fabric Loader từ 0.20.0 và Fabric API từ 0.167.0+26.3. Fabric Loader cung cấp MixinExtras. [Cài đặt](INSTALL.md)

## Fabric 2.10.0 cho Minecraft Java 26.3

Lệnh `./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 27 giây, gồm kiểm thử lõi và `verifyReleaseJar`. Máy build Linux dùng Eclipse Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. Gradle ghi cảnh báo về API cũ trong mã kiểm thử và khả năng tương thích Gradle 10.

JAR nặng 1.649.807 byte và có SHA-256 `b0bf6b75c8d8f2e6aad4e8819a5d0085630ab29399e4c4331b65e18f50f8c0ed`. Kiểm tra ZIP xác nhận hai entrypoint, chín cấu hình Mixin, 338 lớp Java 25, 25 lớp lõi Java 21, 39 bảng loot rương và 13 bản dịch với 638 khóa mỗi tệp. Lớp dựng nhà và hai bảng loot tầng hầm khớp từng byte với 2.9.0. Mã GameTest nằm trong gói kiểm thử riêng. [JAR 2.10.0](releases/kingdoms-of-minecraft-fabric-26.3-2.10.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

Cài Java 25, Fabric Loader từ 0.20.0 và Fabric API từ 0.167.0+26.3 trên cả máy khách và máy chủ. Fabric Loader cung cấp MixinExtras. [Cài đặt](INSTALL.md)

## Fabric 2.9.0 cho Minecraft Java 26.3

Lệnh `./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 27 giây, gồm kiểm thử lõi và `verifyReleaseJar`. Môi trường Linux dùng Eclipse Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Fabric Loom 1.19.6. Gradle ghi cảnh báo về tương thích Gradle 10.

JAR nặng 1.613.464 byte, có SHA-256 `8202c4728cf06d2b7495d5188407cc5cbdeae0f2c10f306868fa9b9bfd28cb52`. Kiểm tra ZIP và metadata xác nhận hai entrypoint, chín cấu hình Mixin, 327 lớp Java 25, 25 lớp lõi Java 21, 39 bảng loot rương và 13 tệp ngôn ngữ với 636 khóa mỗi tệp. Lớp dựng ba mẫu nhà và hai bảng loot tầng hầm khớp từng byte với 2.8.0. Mã GameTest nằm trong gói kiểm thử riêng. [JAR 2.9.0](releases/kingdoms-of-minecraft-fabric-26.3-2.9.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

Cài Java 25, Fabric Loader từ 0.20.0 và Fabric API từ 0.167.0+26.3 trên cả máy khách và máy chủ. Fabric Loader cung cấp MixinExtras. [Cài đặt](INSTALL.md)

## Fabric 2.8.0 cho Minecraft Java 26.3

Lệnh `./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 49 giây trên Linux, gồm kiểm thử lõi và `verifyReleaseJar`. Máy build dùng Java 25, Gradle Wrapper 9.8.2 và Loom 1.19.6.

JAR nặng 1.585.797 byte và có SHA-256 `6cdaf8492bbf8879694e1ece0435222cc6ce4182ea22066bd7fbc477cc3ad208`. Kiểm tra ZIP và metadata xác nhận hai entrypoint, chín cấu hình Mixin, 321 lớp Java 25 và 25 lớp lõi Java 21. JAR chứa hai bảng loot tầng hầm. Bộ GameTest được nạp từ gói riêng khi chạy 81 ca với đúng JAR phát hành. [JAR 2.8.0](releases/kingdoms-of-minecraft-fabric-26.3-2.8.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.7.0 cho Minecraft Java 26.3

Lệnh `./gradlew --offline clean build --stacktrace` trên Linux hoàn tất 18 tác vụ trong 26 giây, gồm kiểm thử lõi và `verifyReleaseJar`. Máy build dùng Java 25, Gradle Wrapper 9.8.2 và Loom 1.19.6.

JAR nặng 1.563.008 byte và có SHA-256 `16d7ca85bf7afbfeea001123ed7984c32a3f89fb717e806377e328b1c6a57952`. Đối chiếu ZIP và metadata xác nhận hai entrypoint, chín cấu hình Mixin, 13 bản dịch có đúng 636 khóa mỗi tệp, 315 lớp Java 25 và 25 lớp lõi Java 21. GameTest chạy từ gói kiểm thử riêng. Máy khách và máy chủ cần Java 25, Fabric Loader từ 0.20.0 và Fabric API 0.167.0+26.3 hoặc bản tương thích. [JAR 2.7.0](releases/kingdoms-of-minecraft-fabric-26.3-2.7.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.6.0 cho Minecraft Java 26.3

Lệnh `./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 58 giây, gồm kiểm thử lõi và kiểm định `verifyReleaseJar`. Môi trường build dùng Java 25, Gradle Wrapper 9.8.2 và Loom 1.19.6.

JAR nặng 1.517.762 byte và có SHA-256 `417e698b4e7227509af4d3526e7b759a79b08c6304faf64242b93b2d33ccfe55`. Tệp ZIP hợp lệ, chứa 326 lớp sản phẩm, bảy cấu hình Mixin và metadata Fabric cho Minecraft 26.3. So với 2.5.1, tài nguyên giao diện, bản dịch, huy hiệu, lớp Iron Golem và lớp bảo vệ lãnh thổ khớp từng byte. Bộ GameTest được nạp riêng. [JAR 2.6.0](releases/kingdoms-of-minecraft-fabric-26.3-2.6.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.5.1 cho Minecraft Java 26.3

Lệnh `./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 1 phút 27 giây trên Linux, gồm bộ kiểm thử lõi và `verifyReleaseJar`. Máy build dùng Eclipse Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Loom 1.19.6.

JAR có SHA-256 `65f09cac46a5155e49764620eb96c1e78042e1b12c59a7b78670879f9ba80b9f`. Kiểm tra ZIP và metadata xác nhận 324 lớp, hai entrypoint, bảy cấu hình Mixin và 13 tệp ngôn ngữ. Trong đó 299 lớp dùng bytecode Java 25 và 25 lớp lõi dùng bytecode Java 21. Cài Java 25, Fabric Loader từ 0.20.0 và Fabric API 0.167.0+26.3 trên cả hai phía. [JAR 2.5.1](releases/kingdoms-of-minecraft-fabric-26.3-2.5.1.jar) · [Cài đặt](INSTALL.md) · [Kiểm thử](TEST_REPORT.md)

## Fabric 2.5.0 cho Minecraft Java 26.3

Lệnh `./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ trong 30 giây trên Linux, gồm kiểm thử lõi và kiểm tra JAR bằng `verifyReleaseJar`. Máy build dùng Eclipse Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Loom 1.19.6. [Hướng dẫn cài đặt](INSTALL.md)

JAR có SHA-256 `639e98b3df916ae32ac7c25685b6a4747af15a553e2cfa0d467c643454d407ac`. Kiểm tra ZIP và metadata xác nhận 322 lớp, hai entrypoint, bảy cấu hình Mixin, 37 bảng loot rương, công thức và tài nguyên hiển thị bộ cổng. Mỗi tệp ngôn ngữ có 625 khóa, gồm 21 khóa mới cho cổng. Các lớp tích hợp dùng bytecode Java 25 và 25 lớp lõi dùng bytecode Java 21. Máy khách và máy chủ dùng Java 25, Fabric Loader từ 0.20.0 và Fabric API từ 0.167.0+26.3. [JAR 2.5.0](releases/kingdoms-of-minecraft-fabric-26.3-2.5.0.jar) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.4.0 cho Minecraft Java 26.3

Đã chạy `./gradlew --offline clean build --stacktrace` trên Linux bằng Eclipse Temurin 25.0.5.1+2, Gradle Wrapper 9.8.2 và Loom 1.19.6. Build thành công trong 29 giây với 18 tác vụ, gồm các bộ kiểm thử lõi và `verifyReleaseJar`. Gradle báo một số API kiểm thử cũ. [Cài đặt](INSTALL.md)

JAR phát hành có SHA-256 `f848259ba5cb3ae93d4a0751d6d0de64e3c522d320aa71922f7c2c037bf49b40`. Kiểm tra ZIP và metadata xác nhận hai entrypoint, bảy cấu hình Mixin, 13 tệp ngôn ngữ và 37 bảng loot rương của mod. Trong 306 lớp, 281 lớp Fabric và client dùng Java 25 (phiên bản bytecode 69), còn 25 lớp lõi dùng Java 21 (phiên bản 65). Máy khách và máy chủ vẫn cần Java 25, Fabric Loader từ 0.20.0 và Fabric API 0.167.0+26.3. MixinExtras 0.5.5 do Loader cung cấp. [JAR 2.4.0](releases/kingdoms-of-minecraft-fabric-26.3-2.4.0.jar) · [Kết quả chạy Minecraft](TEST_REPORT.md)

## Fabric 2.3.0 cho Minecraft Java 26.3

Minecraft Java 26.3, Fabric Loader từ 0.20.0, Fabric API 0.167.0+26.3, Eclipse Temurin Java 25.0.5.1+2. Wrapper 9.8.2, Loom 1.19.6, mapping `official`. Fabric Loader cung cấp MixinExtras. [Cài đặt](INSTALL.md)

Đã chạy `./gradlew --stop` và `./gradlew --offline clean build --stacktrace` trên Linux. Cả 18 tác vụ chạy thành công, gồm kiểm thử lõi và kiểm tra bản JAR. JAR có 292 lớp, bytecode Java 25 phiên bản 69 và SHA-256 `77f100ab9031a6676c57148226bfd9882b700ef58fa5eaffe89116b530d0f3f4`. [JAR 2.3.0](releases/kingdoms-of-minecraft-fabric-26.3-2.3.0.jar)

Bản đóng gói được kiểm tra `fabric.mod.json`, các entrypoint, cấu hình Mixin, dữ liệu sinh thành, mẫu và công thức Que Chỉ Huy, tài nguyên huy hiệu cùng 13 tệp bản dịch. Những Mixin khóa di chuyển và dịch chuyển của 2.2 đã bị loại bỏ. Ca qua cổng đầu tiên đã được hiệu chỉnh để xét vị trí va chạm thực trong block cổng. [Kết quả chạy Minecraft](TEST_REPORT.md)

## Fabric 2.2.0 cho Minecraft Java 26.3

JAR `build/libs/kingdoms-of-minecraft-fabric-26.3-2.2.0.jar` có SHA-256 `192d1288aff796e786f13d6dcf25b6beb994d45b8030835177bc3a8897242575`.

Đã chạy `./gradlew --stop` và `./gradlew --offline clean build --stacktrace` trên Linux bằng Gradle Wrapper 9.8.2, Fabric Loom 1.19.6 và Eclipse Temurin 25.0.5.1+2. Build sạch hoàn tất 18 tác vụ, gồm ba bộ kiểm thử lõi và `verifyReleaseJar`. Gradle báo một số API cũ và cảnh báo về tương thích Gradle 10. Quy trình Windows và yêu cầu cài đặt được ghi riêng. [Hướng dẫn cài đặt](INSTALL.md)

- Minecraft **Java 26.3**, Java **25**, Fabric Loader tối thiểu **0.20.0** và Fabric API **0.167.0+26.3**. Gradle biên dịch với Loader **0.20.1**. Loader đi kèm MixinExtras **0.5.5**.
- JAR đạt kiểm tra toàn vẹn ZIP. Manifest dùng mapping `official`, bytecode Java 25 phiên bản 69, hai entrypoint main và client, 7 cấu hình Mixin, 248 lớp và 131 texture. Recipe và model Que Chỉ Huy, sáu bộ model/texture huy hiệu cùng tài nguyên thế giới nằm trong JAR. Mã GameTest được đóng gói thành bộ thử riêng.
- Đích xử lý gói tin di chuyển của 26.3 được xác minh trong lớp mạng khi người chơi vào server. Lượt trước sửa Xung Phong đạt 27/28 ca do Iron Golem có thể dừng sau va chạm mà chưa đánh trúng. Đã chỉnh kiểm tra mặt đất, va chạm và vật cản của cú xung phong trước khi đóng gói lại. [Kết quả kiểm thử runtime](TEST_REPORT.md)

Đúng JAR 2.2.0 đã chạy 31/31 GameTest trên Fabric độc lập, báo `Done` ở hai lần chạy Dedicated Server Loader 0.20.1 và kết nối client đồ họa Loader 0.20.0 qua localhost. [Báo cáo kiểm thử](TEST_REPORT.md)

## Fabric 2.1.0 cho Minecraft Java 26.3

Đã build sạch bằng Gradle Wrapper 9.8.2 với Loom 1.19.6 và Eclipse Temurin 25.0.5.1+2 trên Linux. Lệnh `./gradlew --offline clean build --stacktrace` hoàn tất 18 tác vụ. Bản đích giữ Minecraft Java 26.3, Fabric Loader tối thiểu 0.20.0 và Fabric API 0.167.0+26.3. Loader đi kèm MixinExtras 0.5.5. Các cảnh báo Gradle và API cũ xuất hiện trong log, build và các bài kiểm thử lõi đều hoàn thành.

JAR phát hành dùng mapping `official`. Kiểm tra ZIP và `verifyReleaseJar` xác nhận hai entrypoint, bốn cấu hình Mixin, 131 lớp, 108 texture và 91 mẫu NBT trung cổ. Mã kiểm thử được đóng gói riêng cho lượt chạy độc lập. SHA-256 `c4371d4224e7c8df3321213449cc227a1adf9d49fa2a6f01a7a8c13859d41e9f`. [JAR 2.1.0](releases/kingdoms-of-minecraft-fabric-26.3-2.1.0.jar)

[Báo cáo kiểm thử 2.1.0](TEST_REPORT.md) ghi kết quả chạy JAR, di chuyển dữ liệu từ bản cũ và các giới hạn của bản phát hành. [Cài đặt và nâng cấp](INSTALL.md)

## Lịch sử Fabric 2.0.1

## Điều tra lỗi 2.0.0

JAR 2.0.0 được kiểm tra có SHA-256 `bbdc7c82858083d78ec76719856e5dbee82bb6527b4f4693ee2a2691b35f4e89`, trùng JAR đã có trong kho Git. Máy chủ Fabric độc lập nạp chính JAR này với Minecraft 26.3, Fabric Loader 0.20.1, Fabric API 0.167.0+26.3 và Java 25, rồi báo `Done`. Năm GameTest của mod đỗ khi chạy JAR đó với trình khởi chạy chính thức. Cùng JAR từng nạp và mở được thế giới Singleplayer trong cấu hình client thử nghiệm.

| Cấu hình đối chứng 2.0.0 | Kết quả |
|---|---|
| Thiếu Fabric API | Fabric Loader báo `Incompatible mods found!` và yêu cầu cài Fabric API `0.167.0+26.3` trở lên. |
| Java 21 thay cho Java 25 | Fabric Loader từ chối vì Fabric API và Kingdoms yêu cầu Java 25. |
| Fabric Loader 0.20.0 hoặc 0.19.3 | Metadata 2.0.0 yêu cầu 0.20.1 trở lên nên Fabric chặn khi phân giải mod. |
| Fabric Loader 0.20.0 với JAR thí nghiệm đã nới metadata | Đỗ năm GameTest của mod và một test Vanilla. Trình khởi chạy chính thức nạp MixinExtras 0.5.5. |
| Fabric Loader 0.19.3 với JAR thí nghiệm đã nới metadata | MixinExtras 0.5.4 báo `ClassCastException` khi biến đổi `ItemStack`. Với riêng Fabric API trên cùng Loader, máy chủ tới được bước EULA. |

Chưa có log của lần khởi động gặp sự cố trên máy người dùng, nên nguyên nhân của lần đó vẫn chưa xác định.

## Kiểm tra đóng gói và mã nguồn

Cả hai JAR chứa `fabric.mod.json` ở gốc với mod ID `kingdomsofmc`, có các lớp main và client tương ứng với entrypoint, hai tệp cấu hình Mixin, dữ liệu lâu đài và 105 texture. Mô hình và hoạt ảnh dân làng được thực hiện trong lớp Java phía client. Minecraft 26.3 phát hành tên lớp và phương thức ở dạng rõ. Dự án dùng Loom `net.fabricmc.fabric-loom` với tác vụ `jar` và manifest namespace `official` để tạo JAR phân phối. Các lớp nhắm Java 25 (class-file version 69).

Đã đối chiếu các đích Mixin về AI, trang bị, độ bền, enchantment, loot và giao dịch với Minecraft 26.3. Spawn, worldgen và networking dùng API Fabric hoặc Minecraft và dữ liệu tích hợp. Kết quả rà soát mã build, source set và metadata cho thấy các dependency runtime đều thuộc Minecraft hoặc Fabric. Các gói và tài liệu nền tảng cũ trong kho lưu lịch sử nằm ngoài JAR Fabric.

## Bản sửa

- Ghim Loom `1.19.6`, bản đã được giải quyết từ `1.19-SNAPSHOT` trong build trước. [Maven Fabric](https://maven.fabricmc.net/net/fabricmc/fabric-loom/maven-metadata.xml)
- Cho phép Fabric Loader 0.20.0 và khai báo MixinExtras 0.5.5 trở lên trong metadata. Fabric Loader phù hợp tự cung cấp MixinExtras. Profile khuyến nghị tiếp tục dùng Loader 0.20.1.
- Bổ sung Gradle `verifyReleaseJar` để kiểm tra metadata Fabric, lớp main/client, đích Mixin, lớp lõi, cấu trúc lâu đài và texture trong JAR phân phối.
- Khai báo Mixin 0.8.7, mức tương thích Java 25 và chữ ký đích cụ thể cho hook chọn mục tiêu, đánh cận chiến, rơi đồ và va chạm đạn của xác sống.
- Bổ sung quy trình kiểm tra profile và thay JAR trong [INSTALL.md](INSTALL.md).

| Tệp đã sửa | Nội dung |
|---|---|
| `build.gradle`, `build.bat` | Phiên bản 2.0.1, Loom ổn định, tác vụ kiểm tra và tên JAR Windows. |
| `fabric.mod.json`, `kingdomsofmc.undead.mixins.json` | Yêu cầu Fabric Loader, MixinExtras, Mixin và Java. |
| `UndeadMobMixin.java`, `UndeadProjectileMixin.java` | Chữ ký selector chính xác cho Minecraft 26.3. |
| `README.md`, `INSTALL.md`, `CHANGELOG.md`, `TEST_REPORT.md`, `BUILD_REPORT.md` | Hướng dẫn cài đặt, nhật ký và bằng chứng kiểm thử. |

## Build và chạy thử

Cấu hình đích là Minecraft Java 26.3, Fabric Loader 0.20.0 hoặc 0.20.1, Fabric API 0.167.0+26.3, Java 25, Gradle Wrapper 9.8.2 và Loom 1.19.6. [Profile Fabric chính thức](https://meta.fabricmc.net/v2/versions/loader/26.3/0.20.1/profile/json) · [Fabric API chính thức](https://github.com/FabricMC/fabric-api/releases/tag/0.167.0%2B26.3)

Đã chạy `./gradlew --stop` rồi `./gradlew clean build --stacktrace` trên Linux. Cả 18 tác vụ hoàn thành, gồm `verifyReleaseJar` và ba bộ kiểm thử phần lõi. Gradle báo cảnh báo API đã lỗi thời trong mã hiện tại. Có thể dùng `gradlew.bat clean build --stacktrace` hoặc `build.bat` để build trên Windows.

Gradle tạo JAR trong `build/libs/`. Kiểm tra toàn vẹn ZIP đã đỗ. SHA-256 của bản build này là `f669f08b1b251e384139a6e9a20d65906b44fbf0fdb1d67528b049d5702d167f`. [JAR Fabric 2.0.1](https://github.com/vuongq303/files/blob/a8c56824557d7a4f5ff22142d0cde71dbaca0b29/kingdoms-of-minecraft/releases/kingdoms-of-minecraft-fabric-26.3-2.0.1.jar)

Lần build sạch sau khi thu gọn dự án cho Java Edition tạo lại JAR có cùng SHA-256 và đỗ lại 5/5 GameTest của mod trên trình khởi chạy Dedicated Server chính thức với Loader 0.20.0.

| Kiểm thử 2.0.1 | Kết quả |
|---|---|
| Môi trường nền sạch | Vanilla 26.3, rồi Fabric Loader 0.20.1 với Fabric API 0.167.0+26.3 và mô-đun GameTest chính thức, đều khởi tạo thế giới riêng và đỗ `minecraft:always_pass`. Cả hai lượt chạy không nạp Kingdoms. |
| Dedicated Server, Loader 0.20.1 | Trình khởi chạy Fabric chính thức nạp đúng JAR có SHA-256 bên trên, nhận diện `kingdomsofmc 2.0.1`, báo `Done` và nạp dữ liệu thế giới. |
| GameTest qua Gradle, Loader 0.20.1 | `./gradlew runGameTest --stacktrace` đỗ 5/5. Báo cáo XML nằm ở `run-gametest/reports/kingdoms-game-tests.xml`. |
| GameTest với JAR phân phối, Loader 0.20.0 | Trình khởi chạy Fabric chính thức nạp đúng JAR và đỗ năm test của mod cùng một test Vanilla. |
| Từ chối Loader 0.19.3 | Loader báo cả hai điều kiện thiếu, Fabric Loader từ 0.20.0 và MixinExtras từ 0.5.5, trước khi Minecraft bắt đầu khởi tạo. |
| Fabric Client, Loader 0.20.0 | Microsoft OpenJDK 25.0.5.1+2 nạp đúng JAR 2.0.1, mở giao diện và kết nối tới Dedicated Server Loader 0.20.1 qua localhost. Client hiển thị thế giới và nhận kết quả lệnh `/kingdom info` cho vương quốc thử với một chunk đã chiếm. |
| Client mở bản sao thế giới thử đã tồn tại | JAR 2.0.1 hiển thị mô hình humanoid với hai tay độc lập và bảy kiểu vùng dân làng. |
| Lưu dữ liệu và khởi động lại | Máy chủ dừng sạch rồi khởi động lại với đúng JAR 2.0.1. Lệnh `kingdom debug` xác nhận nạp một vương quốc. Đọc dữ liệu đã lưu xác nhận `QARealm` và chunk Overworld `(0, -1)`. |
| Windows, xác thực tài khoản trực tuyến và modpack của người dùng | Chưa kiểm thử. Phiên client/server dùng tài khoản thử cục bộ, trên loopback có whitelist. |
