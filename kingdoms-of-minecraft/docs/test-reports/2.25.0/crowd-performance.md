# Đo hiệu năng xây dựng trong khu vực đông sinh vật

Minecraft Java 26.3, Dedicated Fabric Loader 0.20.1 và Fabric API 0.167.0+26.3 trên Temurin 25.0.5.1+2. Máy Linux dùng quota 4 CPU. JVM chạy với 2 CPU được nhận diện, heap tối thiểu 768 MiB và tối đa 1.536 MiB. Mỗi bản mở một thế giới phẳng mới seed 42 với cùng cài đặt, mô phỏng và tầm nhìn 5 chunk. Một người chơi Creative nhúng trong server giữ chunk. Phép đo tắt sinh sinh vật tự nhiên và duy trì buổi trưa.

Ba ca có 50, 100 và 200 sinh vật gồm thợ xây, dân làng, bò, cừu và heo. Ca 50 có một thợ. Hai ca còn lại có hai thợ. Các sinh vật được bật AI. Cả hai lượt có hàng rào quanh sân, tăng máu thực thể thử và tắt sát thương do dồn quá đông để giữ ổn định số lượng. Vị trí ban đầu, UUID của thực thể và các lối vòng qua tường đá giống nhau giữa hai bản. Sau 180 tick làm nóng cho từng nhóm, một công trình nhà thợ cung được thanh toán từ kho qua hàm `BlueprintConstruction.start`. Cửa sổ đo tập trung vào AI sau khi giao việc. Thợ được đặt cách công trình khoảng 20 block khi chuẩn bị sân. Mỗi ca đo 400 tick với nhịp mục tiêu 20 TPS. Hai bản chạy tuần tự và chỉ có một lượt cho mỗi bản. Hành vi của đám đông và ID ngẫu nhiên của công trình có thể khác giữa các lượt.

- JAR `2.24.0` có SHA-256 `b2e7001f618ceac10d2fb35674994607f66151bc50f8715a474cb5362555ea33`.
- JAR `2.25.0` có SHA-256 `381394af2a670b00ece35008d4a54cc2d8b4bf3f0f4e5ce399d4dcbc59395f5d`.

## So sánh hai bản phát hành

| Sinh vật | Thợ | JAR | TPS | MSPT | P95 (ms) | P99 (ms) | CPU luồng máy chủ (ms/tick) | RSS trung vị (MiB) | Heap trung vị / đỉnh (MiB) | Bước thi công sau 400 tick |
|---:|---:|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 50 | 1 | 2.24.0 | 20.025 | 3.729 | 5.365 | 7.749 | 3.534 | 936.57 | 307.00 / 381.00 | 16/134 |
| 50 | 1 | 2.25.0 | 20.032 | 3.604 | 6.258 | 9.212 | 3.802 | 925.05 | 345.50 / 411.50 | 16/134 |
| 100 | 2 | 2.24.0 | 20.006 | 5.102 | 7.452 | 10.532 | 5.174 | 998.09 | 459.50 / 617.50 | 28/134 |
| 100 | 2 | 2.25.0 | 20.005 | 4.951 | 7.089 | 9.134 | 5.072 | 986.54 | 374.00 / 527.00 | 25/134 |
| 200 | 2 | 2.24.0 | 20.005 | 8.193 | 11.734 | 18.023 | 8.214 | 999.87 | 349.50 / 621.00 | 24/134 |
| 200 | 2 | 2.25.0 | 20.004 | 8.108 | 11.652 | 15.693 | 8.223 | 987.76 | 461.00 / 621.00 | 19/134 |

| Sinh vật | JAR | AI sinh vật (ms/tick) | AI dân làng (ms/tick) | Xây dựng (ms/tick) | Khu định cư (ms/tick) | Tìm đường (ms/tick) | Lượt gọi tìm đường | Ghi nhận bước đầu tiên (tick) |
|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 50 | 2.24.0 | 1.6255 | 1.4269 | 0.1183 | 0.0022 | 0.0188 | 19 | 80 |
| 50 | 2.25.0 | 1.3959 | 1.2048 | 0.1377 | 0.0016 | 0.0103 | 10 | 80 |
| 100 | 2.24.0 | 2.3772 | 1.9758 | 0.1148 | 0.0012 | 0.1652 | 229 | 80 |
| 100 | 2.25.0 | 2.1542 | 1.7547 | 0.1201 | 0.0010 | 0.1293 | 200 | 80 |
| 200 | 2.24.0 | 3.7268 | 3.2785 | 0.1062 | 0.0012 | 0.0996 | 192 | 80 |
| 200 | 2.25.0 | 3.7539 | 3.3224 | 0.0938 | 0.0011 | 0.0742 | 175 | 80 |

TPS dựa trên thời gian chạy thực. MSPT đo giữa hai sự kiện tick Fabric trên Dedicated Server. Tệp đo riêng ghi thời gian của các hàm AI lồng nhau. AI dân làng nằm trong AI sinh vật, còn tìm đường có thể nằm trong cả việc xây dựng lẫn AI. Số lượt gọi tìm đường tính ở tầng `PathNavigation` và gồm cả các yêu cầu trả về đường đã có. Tại các mẫu cách nhau 20 tick, tất cả sinh vật đều sống trong chunk đang mô phỏng. Số bước hoàn thành và bộ nhớ cũng được ghi theo nhịp này. Mốc bước đầu tiên có độ phân giải 20 tick. Các cửa sổ bộ nhớ ngắn chưa đủ để đánh giá rò rỉ trong nhiều giờ chạy.

- Cgroup ghi 0/1106 kỳ bị giới hạn CPU trong toàn bộ lượt chạy 2.24.0, với thời gian bị giới hạn 0.000 giây. Số này gồm cả khởi động và lưu thế giới trên máy dùng chung.
- Cgroup ghi 0/1098 kỳ bị giới hạn CPU trong toàn bộ lượt chạy 2.25.0, với thời gian bị giới hạn 0.000 giây. Số này gồm cả khởi động và lưu thế giới trên máy dùng chung.

Trong phép đo này, cả ba ca duy trì khoảng 20 TPS. MSPT trung bình giảm khoảng 1–3% và lượt gọi tìm đường giảm khoảng 9–47%, tùy số sinh vật. Thời gian AI dân làng giảm ở ca 50 và 100 rồi tăng nhẹ ở ca 200. CPU luồng máy chủ và phân vị cao thay đổi theo từng ca. RSS trung vị giảm khoảng 11–12 MiB, trong khi heap trung vị tăng ở ca 50 và 200, giảm ở ca 100.

Hai bản đều ghi nhận bước thi công đầu tiên ở mốc lấy mẫu 80 tick. Sau 400 tick, 2.25.0 hoàn thành cùng số bước ở ca 50 và ít hơn ở hai ca đông hơn. Cả ba công trình 2.25.0 đều còn hoạt động khi kết thúc cửa sổ đo. Mỗi điều kiện có một lượt đo, nên độ chênh nhỏ về MSPT hoặc bộ nhớ cần được xem cùng thời lượng và biến động của công trường.

Phép đo chạy trên máy chủ không có giao diện và dừng sau 400 tick cho mỗi công trình. Các lượt kiểm tra hoàn thành công trình và khôi phục tiến độ sau khi mở lại thế giới được thực hiện riêng. Chưa đo FPS phía client trong phép thử này.

## Lượt thăm dò trước phép đo đối chiếu

Hai lượt dưới đây giữ nguyên điều kiện trong Minecraft. Tải CPU từ các tiến trình khác trong lượt 2.24.0 cao hơn lượt 2.25.0. Dữ liệu này được lưu lại để đối chiếu điều kiện thử, bên cạnh các lượt chính ở trên.

| Sinh vật | MSPT 2.24.0 | MSPT bản 2.25.0 thăm dò | Lượt gọi tìm đường 2.24.0 / 2.25.0 | Bước thi công 2.24.0 / 2.25.0 |
|---:|---:|---:|---:|---:|
| 50 | 4.814 | 5.169 | 17 / 11 | 16 / 16 |
| 100 | 11.296 | 4.729 | 238 / 193 | 24 / 28 |
| 200 | 13.721 | 8.752 | 214 / 167 | 32 / 19 |

- JAR `2.24.0`, SHA-256 `b2e7001f618ceac10d2fb35674994607f66151bc50f8715a474cb5362555ea33`. Cgroup ghi 512/1304 kỳ bị giới hạn CPU, tổng 34.155 giây.
- JAR `2.25.0 thăm dò`, SHA-256 `ccd6fa60c1f6af11ac0c7b3a1dd28fae7943049c454839dc6a8590709182d462`. Cgroup ghi 16/1115 kỳ bị giới hạn CPU, tổng 0.367 giây.

## Dữ liệu gốc

### 2.24.0

```text
CROWD_ARMED case=0 mobs=50 crew=1 origin=BlockPos{x=12, y=-60, z=-32} approach=20 seed=42
CROWD_BEGIN mobs=50 crew=1 tick=214 liveTicking=50 progress=0 total=134 stage=TRAVELLING reason=null workers=[-8, -60, -34]
CROWD_END mobs=50 crew=1 tick=614 liveTicking=50 progress=16 total=134 stage=BUILDING reason=null workers=[14, -59, -41]
CROWD_RESULT mobs=50 crew=1 ticks=400 tps=20.025 mspt=3.729 p50=3.204 p95=5.365 p99=7.749 threadCpuMspt=3.534 heapMedianMiB=307.00 heapMaxMiB=381.00 rssMedianMiB=936.57 minTicking=50 mobAiMspt=1.6255 villagerAiMspt=1.4269 constructionMspt=0.1183 settlementMspt=0.0022 pathMspt=0.0188 paths=19 progress=16 total=134 firstWorkTick=80 lastWorkTick=400 movingSamples=13 longestStillTicks=40 maxCrew=1 maxNavigating=1 status=ACTIVE
CROWD_ARMED case=1 mobs=100 crew=2 origin=BlockPos{x=12, y=-60, z=0} approach=20 seed=42
CROWD_BEGIN mobs=100 crew=2 tick=809 liveTicking=100 progress=0 total=134 stage=TRAVELLING reason=null workers=[-8, -60, -2, -8, -60, 1]
CROWD_END mobs=100 crew=2 tick=1209 liveTicking=100 progress=28 total=134 stage=TRAVELLING reason=null workers=[15, -59, -8, 12, -59, -6]
CROWD_RESULT mobs=100 crew=2 ticks=400 tps=20.006 mspt=5.102 p50=4.772 p95=7.452 p99=10.532 threadCpuMspt=5.174 heapMedianMiB=459.50 heapMaxMiB=617.50 rssMedianMiB=998.09 minTicking=100 mobAiMspt=2.3772 villagerAiMspt=1.9758 constructionMspt=0.1148 settlementMspt=0.0012 pathMspt=0.1652 paths=229 progress=28 total=134 firstWorkTick=80 lastWorkTick=400 movingSamples=19 longestStillTicks=20 maxCrew=2 maxNavigating=2 status=ACTIVE
CROWD_ARMED case=2 mobs=200 crew=2 origin=BlockPos{x=12, y=-60, z=32} approach=20 seed=42
CROWD_BEGIN mobs=200 crew=2 tick=1404 liveTicking=200 progress=0 total=134 stage=TRAVELLING reason=null workers=[-8, -60, 30, -8, -60, 33]
CROWD_END mobs=200 crew=2 tick=1804 liveTicking=200 progress=24 total=134 stage=TRAVELLING reason=null workers=[12, -60, 25, 11, -60, 25]
CROWD_RESULT mobs=200 crew=2 ticks=400 tps=20.005 mspt=8.193 p50=7.722 p95=11.734 p99=18.023 threadCpuMspt=8.214 heapMedianMiB=349.50 heapMaxMiB=621.00 rssMedianMiB=999.87 minTicking=200 mobAiMspt=3.7268 villagerAiMspt=3.2785 constructionMspt=0.1062 settlementMspt=0.0012 pathMspt=0.0996 paths=192 progress=24 total=134 firstWorkTick=80 lastWorkTick=380 movingSamples=18 longestStillTicks=40 maxCrew=2 maxNavigating=2 status=ACTIVE
```

### 2.25.0

```text
CROWD_ARMED case=0 mobs=50 crew=1 origin=BlockPos{x=12, y=-60, z=-32} approach=20 seed=42
CROWD_BEGIN mobs=50 crew=1 tick=215 liveTicking=50 progress=0 total=134 stage=TRAVELLING reason=null workers=[-8, -60, -34]
CROWD_END mobs=50 crew=1 tick=615 liveTicking=50 progress=16 total=134 stage=BUILDING reason=null workers=[13, -59, -41]
CROWD_RESULT mobs=50 crew=1 ticks=400 tps=20.032 mspt=3.604 p50=3.135 p95=6.258 p99=9.212 threadCpuMspt=3.802 heapMedianMiB=345.50 heapMaxMiB=411.50 rssMedianMiB=925.05 minTicking=50 mobAiMspt=1.3959 villagerAiMspt=1.2048 constructionMspt=0.1377 settlementMspt=0.0016 pathMspt=0.0103 paths=10 progress=16 total=134 firstWorkTick=80 lastWorkTick=400 movingSamples=11 longestStillTicks=40 maxCrew=1 maxNavigating=1 status=ACTIVE
CROWD_ARMED case=1 mobs=100 crew=2 origin=BlockPos{x=12, y=-60, z=0} approach=20 seed=42
CROWD_BEGIN mobs=100 crew=2 tick=810 liveTicking=100 progress=0 total=134 stage=TRAVELLING reason=null workers=[-8, -60, -2, -9, -60, 2]
CROWD_END mobs=100 crew=2 tick=1210 liveTicking=100 progress=25 total=134 stage=TRAVELLING reason=null workers=[15, -59, -7, 12, -60, -5]
CROWD_RESULT mobs=100 crew=2 ticks=400 tps=20.005 mspt=4.951 p50=4.616 p95=7.089 p99=9.134 threadCpuMspt=5.072 heapMedianMiB=374.00 heapMaxMiB=527.00 rssMedianMiB=986.54 minTicking=100 mobAiMspt=2.1542 villagerAiMspt=1.7547 constructionMspt=0.1201 settlementMspt=0.0010 pathMspt=0.1293 paths=200 progress=25 total=134 firstWorkTick=80 lastWorkTick=400 movingSamples=20 longestStillTicks=0 maxCrew=2 maxNavigating=2 status=ACTIVE
CROWD_ARMED case=2 mobs=200 crew=2 origin=BlockPos{x=12, y=-60, z=32} approach=20 seed=42
CROWD_BEGIN mobs=200 crew=2 tick=1405 liveTicking=200 progress=0 total=134 stage=TRAVELLING reason=null workers=[-8, -60, 30, -8, -60, 33]
CROWD_END mobs=200 crew=2 tick=1805 liveTicking=200 progress=19 total=134 stage=BUILDING reason=null workers=[15, -60, 28, 14, -59, 31]
CROWD_RESULT mobs=200 crew=2 ticks=400 tps=20.004 mspt=8.108 p50=7.685 p95=11.652 p99=15.693 threadCpuMspt=8.223 heapMedianMiB=461.00 heapMaxMiB=621.00 rssMedianMiB=987.76 minTicking=200 mobAiMspt=3.7539 villagerAiMspt=3.3224 constructionMspt=0.0938 settlementMspt=0.0011 pathMspt=0.0742 paths=175 progress=19 total=134 firstWorkTick=80 lastWorkTick=400 movingSamples=20 longestStillTicks=0 maxCrew=2 maxNavigating=2 status=ACTIVE
```
