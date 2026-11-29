# Báo cáo hiệu năng

## Fabric 2.4.0

Đo bằng Dedicated Server chính thức trên bản sao lưu thành đồng bằng seed `42`, tọa độ tâm `(496, 77, -752)`. Thành rộng 256 × 256 block và đã có đủ đội hình trước phép đo. Máy ảo dùng quota 4 vCPU trên Xeon 8573C, Temurin 25, tầm nhìn 12 chunk, tầm mô phỏng 10 chunk và độ khó Peaceful. Một người chơi thử nạp vùng bằng cơ chế Minecraft thông thường. Mỗi lượt làm nóng ít nhất 550 tick rồi đo 300 tick. Số liệu MSPT dùng 100 mẫu cuối. Cột dân làng bao gồm vua và lính.

| Bản chạy | Dân làng | Lính | Iron Golem nâng cấp | TPS | MSPT trung bình | P95 | P99 |
|---|---:|---:|---:|---:|---:|---:|---:|
| Bản tích hợp `49ec0fef` | 129 | 80 | 8 | 18,34 | 56,15 | 119,30 | 260,21 |
| JAR bàn giao `f848259b` | 128 | 80 | 8 | 20,94 | 38,55 | 91,28 | 242,74 |

Giá trị 20,94 TPS xuất hiện trong khoảng lấy mẫu ngắn khi server đuổi tick. Nhịp mục tiêu của máy chủ là 20 TPS. Trong lúc đầu nạp chunk ở các lượt kiểm thử song song, server ghi cảnh báo trễ tick. Các giá trị trên phản ánh một thành đã tải. Chưa có số đo cho nhiều thành và nhiều người chơi hoạt động cùng lúc.

[Nhật ký đo, kiểm tra kho báu và đường về lò rèn](docs/test-reports/2.4.0/performance.txt)

## Fabric 2.3.0

### Mô hình chạy

- Thành tự sinh dùng khoảnh cấu trúc tối đa 8 × 8 chunk. Chunk nào được sinh thì khoảnh tương ứng mới đặt công trình. Không giữ cả thành phố luôn tải. Dân và lính được tạo dần tại các khu có điểm xuất hiện hợp lệ, theo hồ sơ quy mô và giới hạn server.
- Chỉ mục lãnh thổ và đoạn tường dùng dimension và tọa độ chunk. Lính tra tường gần mục tiêu, nhận diện tư cách thành viên hoặc khách, rồi dùng đường đi và giới hạn truy đuổi. Nhà, trạm nghề và quân đồn trú dùng kiểm tra chunk đã tải cùng ngân sách cập nhật.
- Tầm mặc định là 10 block tính từ tường, giới hạn truy đuổi 32 block. Các giới hạn dân số, quân số, lượt tuyển, khoảng cách phòng thủ và hồ sơ thành phố có thể chỉnh trong cấu hình.
- Khách và người chơi không mất lượt di chuyển vì ranh giới. Kiểm tra quyền tài sản chỉ chạy ở thao tác tương ứng, như tương tác kho, sửa khối hoặc va chạm đạn.

### Phương pháp đo

Thử trong tiến trình Dedicated Server Fabric riêng bằng Java 25. Lấy thời gian tick do Minecraft báo và đo số tick thực tế trên thời gian trôi tường. Mẫu gần một người chơi phản ánh khu đã tải quanh người đó. Quy mô hồ sơ thành phố và số thực thể đang được mô phỏng là hai số khác nhau.

### Đo khi tích hợp

Máy ảo dùng chung quota 4 vCPU trên Xeon 8573C và JDK Temurin 25.0.5.1+2. Dedicated Server dùng Fabric Loader 0.20.1, Fabric API 0.167.0+26.3, tầm mô phỏng 10 chunk và tầm nhìn 12 chunk. Mỗi mẫu đo TPS kéo dài 200 tick. MSPT và phần trăm vị do `tick query` đọc 100 mẫu cuối. Cột dân làng bao gồm lính.

| Bản dựng và khu vực | Dân làng | Lính | Golem | TPS thực đo | MSPT trung bình | P95 | P99 |
|---|---:|---:|---:|---:|---:|---:|---:|
| Thử tích hợp `0bfc954f`, khu định cư cũ seed 0 | 8 | 3 | 2 | 20,03 | 30,7 | 75,6 | 267,1 |
| Thử tích hợp `0bfc954f`, trung tâm thành 512 block mới sinh seed 42 | 24 | 22 | 0 | 17,19 | 58,2 | 148,1 | 303,9 |

Lượt đầu khám phá thành 512 ở X 1536, Z −1120 sinh chunk trong khi các tiến trình kiểm thử khác đang chạy trên cùng quota. Server báo chậm hơn nhịp mục tiêu. Mẫu này cho thấy chi phí lúc sinh khu phố mới. Chưa đo khi toàn bộ 120 dân thường, 70 quân và 10 golem của hồ sơ Large cùng được tải. [Trích nhật ký đo](docs/test-reports/2.3.0/performance.txt)

### Đo trên đúng JAR bàn giao

JAR `77f100ab` chạy trên bản sao thành Large seed 42 đã sinh và lưu trước đó. Một người chơi thử trong world, độ khó Peaceful, tầm mô phỏng 10 chunk, tầm nhìn 12 chunk và đếm thực thể trong 180 block. Mỗi điểm chờ 200 tick để tải, rồi đo 200 tick. Bộ kiểm thử khác vẫn dùng chung quota trong lượt này.

| Khu vực | Dân làng | Lính | Golem | TPS thực đo | MSPT trung bình | P95 | P99 |
|---|---:|---:|---:|---:|---:|---:|---:|
| Trung tâm X 1536, Y 76, Z −1120 | 25 | 22 | 0 | 12,35 | 55,6 | 116,0 | 1.202,6 |
| Gần cổng đông X 1784, Y 63, Z −1120 | 11 | 7 | 1 | 20,74 | 46,1 | 110,8 | 240,4 |

Mẫu tại trung tâm giảm dưới 20 TPS và có tick kéo dài hơn một giây. Giá trị 20,74 TPS ở cổng đông được đo trong một khoảng ngắn có cơ chế đuổi tick, trong khi cấu hình mục tiêu vẫn là 20 TPS. Lượt đo cho thấy mức tải của hai nhóm cục bộ trên máy thử, chưa xác nhận cả thành phố giữ được 20 TPS khi đông người chơi. [Log đo](docs/test-reports/2.3.0/performance.txt)

Lượt đo lại dùng cùng JAR, Loader 0.20.0 và bản sao thành đã sinh. Khi tải từ các tiến trình kiểm thử khác giảm, máy chủ chờ 550 tick rồi đo 300 tick tại trung tâm. Trong bán kính 180 block có 27 dân làng, gồm 23 lính. Không ghi nhận golem trong bán kính này. Máy chủ đạt **19,98 TPS**, trung bình **16,7 MSPT**, P95 **31,3 ms** và P99 **98,8 ms** theo `tick query`. Đây là kết quả của một người chơi ở khu trung tâm đã tải. [Log đo](docs/test-reports/2.3.0/performance.txt)
