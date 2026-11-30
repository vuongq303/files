# Kiểm thử cổng thành, dân làng và công trình tự sinh trên Dedicated Server

Bản 2.12.0 đã chạy bằng JAR SHA-256 `3cab811c610e1509e3c24376b8775b29524221e946aedc7f4e002e9fa9f1d5cb` trên Minecraft Java 26.3, Fabric Loader 0.20.1, Fabric API 0.167.0+26.3 và JDK 25. Máy chủ độc lập tải seed 42. Người chơi quan sát kết nối qua kênh thử nghiệm để giữ các chunk hoạt động. Máy chủ đổi giờ qua lệnh Minecraft và chạy các tick thật. Lượt này tắt mob spawn để tách lịch cổng khỏi báo động do giao chiến.

## Sinh công trình

- Thành tại `(496, 77, -752)` và thành tại `(1488, 64, 976)` sinh trong cùng thế giới. Mỗi thành có dân số 129 theo dữ liệu khu định cư, gồm 80 lính và 49 dân cư tính cả vua. Kiểm tra trong game ghi nhận đủ 20 lính tường thành, 8 lính cổng chính, 12 lính lâu đài và 40 lính khu vực trong thành ở mỗi thành.
- Làng Vanilla `minecraft:village_plains` tại `(656, -304)` có 186 mảnh jigsaw và 7 dân làng Vanilla đang hoạt động. Bản 2.11.1 dùng cùng seed không có mẫu làng Vanilla Jigsaw trong registry vì các cấu hình làng của Minecraft đã bị thay thế.
- Mỗi thành 128 × 128 sinh một cổng nâng. Lượt thử bổ sung một hàng cổng phụ 5 ô cho mỗi thành qua cơ chế nhận diện marker cũ để kiểm tra khả năng xử lý cổng cũ.

## Lịch cổng và khởi động lại

Hai cổng nâng đều nằm trên ranh giới hai chunk theo trục X. Máy chủ quan sát block thật trong các khung cổng và trạng thái mở của từng ô cổng phụ. Cả bốn cổng giữ 500 HP và giữ nguyên UUID trong toàn bộ lượt thử.

| Thời điểm | Hai cổng nâng | Hai cổng phụ |
| --- | --- | --- |
| Trưa, tick 2000 | Nâng đủ 7 nấc | Mở đủ 5/5 ô |
| Đêm đầu, tick 2150 và 3100 | Hạ xuống nấc 0 | Đóng cả 5 ô |
| Sáng, tick 3500 | Nâng đủ 7 nấc | Mở đủ 5/5 ô |
| Đêm thứ hai, tick 4600 | Hạ xuống nấc 0 | Đóng cả 5 ô |
| Mở lại cùng save, đồng hồ 42000 | Vẫn ở nấc 0 | Vẫn đóng cả 5 ô |
| Sáng sau khi mở lại | Nâng đủ 7 nấc | Mở đủ 5/5 ô |

Đêm đầu và đêm sau khi mở lại, một dân làng có quyền nhập cảnh đứng sát từng cổng phụ trong 95 tick. Bốn cổng vẫn đóng khi lấy mẫu. Cả hai lượt chạy Dedicated đều báo `Done`, lưu thế giới và thoát bình thường. Hai nhóm cư dân giữ nguyên 49 UUID qua lần mở lại.

## Khôi phục cổng chưa đăng ký

Bản thử trước có SHA-256 `b38f4f0ee9c3fc4c62ded0652404edbce2c6fafc98f465d388d4ce56bdd39f46`. Tại thành thứ hai, dữ liệu lưu có marker cổng và nền đủ 11 block. Một cây cỏ thấp do thế giới sinh tại `(1490, 64, 1039)` là block duy nhất khác không khí trong 143 ô của hành trình cổng. Cổng không đăng ký trên bản thử đó.

Bản `3cab811c` mở bản sao nguyên trạng. Khi hai chunk của khung cổng tải đủ, máy chủ đăng ký đúng cổng, mở hết 7 nấc ban ngày và hạ về 0 ban đêm. Thế giới gốc của bản thử trước giữ nguyên mã băm của tệp chunk block, tệp entity và tệp dữ liệu cổng sau khi chạy bản sao. Bản `3cab811c` cũng sinh được hai cổng từ đầu trên thế giới mới dùng cùng seed.

## Công việc và giờ ngủ

Ban ngày, tất cả dân làng có điểm làm việc Vanilla được theo dõi đều ở trong vòng 8 block từ điểm của mình tại lượt lấy mẫu đầu tiên, lần lượt là 27/27 và 25/25. Ban đêm, lượt kiểm tra đối chiếu tư thế ngủ với block giường đang được chiếm dụng. Khi trời sáng, cả hai thành đều còn 0 người ngủ.

| Mốc lấy mẫu | Thành `(496, 77, -752)` | Thành `(1488, 64, 976)` |
| --- | --- | --- |
| Đêm đầu sau 1.100 tick | 35/42 giường được sử dụng | 34/42 |
| Đêm thứ hai sau 1.100 tick | 34/42 | 36/42 |
| Sau khi mở lại save lúc nửa đêm | 36/42 | 36/42 |

Bản 2.11.1 có 39/42 giường được sử dụng sau 1.100 tick đêm tại cùng thành `(496, 77, -752)`. Kiểm tra save của đêm thứ hai trên `3cab811c` cho thấy cả 14 người có giường riêng nhưng còn thức đều đã vào đúng tầng ngủ. Trong đó 12 người đứng cách điểm tiếp cận đã định 0,53–0,96 block, còn đầu giường cách 2,22–2,86 block nên vượt ngưỡng kiểm tra 2,15 block. Hai người còn lại đã đứng sát lối bên cạnh chân giường. Kết quả ngủ ghi ở đây thuộc riêng JAR `3cab811c`.

Lượt kiểm tra xác nhận số lính sống, trạng thái tìm đường và thông tin nhiệm vụ đã lưu. Máy chủ không bật giao diện đồ họa và lượt thử không kiểm tra toàn bộ đường tuần tra trong giao chiến.

Nhật ký gốc trong fixture `/tmp/kingdom-212-native-cycles.XSQYtp/` gồm `fresh/server/first.log`, `fresh/server/restart.log`, `recovery-diagnostic/server/restart.log`, `candidate-aperture-audit.txt` và `fresh-midnight-audit.json`.
