# Báo cáo hiệu năng

## Fabric 2.26.0 so với 2.25.0

Hai JAR chạy trên các bản sao giống nhau của một công trình tháp canh đã thanh toán với cùng một thợ. Bộ đo ghi 500 tick ở nhịp máy chủ thông thường sau 120 tick làm nóng. Dữ liệu gồm TPS, MSPT, thời gian CPU luồng máy chủ, heap, lượt bị giới hạn CPU và tiến độ đặt khối. [Dữ liệu Dedicated Server](docs/test-reports/2.26.0/native-construction.md)

## Fabric 2.25.0 so với 2.24.0

Phép đo trên Dedicated Server dùng các sân thử 50, 100 và 200 sinh vật. Báo cáo ghi TPS, MSPT, thời gian xử lý AI, lượt gọi tìm đường, bộ nhớ và số bước thi công trong từng cửa sổ 400 tick. [Phép đo và số liệu gốc](docs/test-reports/2.25.0/crowd-performance.md)

## Fabric 2.20.0 so với 2.19.1

Đo thực tế với 80 lính và 80 Zombie trong cùng sân Flat seed 42. Mỗi lượt lấy 400 tick sau 240 tick làm nóng. Hai phe cùng gây sát thương. Trong ca Dedicated, sân thử còn có 12 dân thường và 4 Warden Golem. FPS do Minecraft ghi từ một máy khách localhost dùng OpenGL phần mềm Mesa llvmpipe.

| Kịch bản | JAR | TPS | MSPT trung bình | P95 (ms) | P99 (ms) | FPS trung vị |
|---|---|---:|---:|---:|---:|---:|
| Client + Dedicated | `2.19.1` | 20,003 | 9,632 | 14,072 | 18,743 | 12,0 (11–13) |
| Client + Dedicated | `2.20.0` | 19,998 | 11,378 | 16,142 | 63,334 | 11,0 (8–13) |
| Dedicated có dân làng và Warden | `2.19.1` | 19,997 | 15,589 | 38,286 | 54,973 | — |
| Dedicated có dân làng và Warden | `2.20.0` | 20,000 | 13,530 | 29,682 | 70,502 | — |

MSPT trung bình tăng 18,1% trong lượt có máy khách và giảm 13,2% trong lượt Dedicated. CPU máy chủ trong lượt đồ họa 37,2% → 40,8%. RSS máy chủ 1.303,6 → 1.253,0 MiB. CPU và RSS từng lượt có trong số liệu gốc.

Lượt đồ họa ghi 0/201 → 1/201 kỳ giới hạn CPU. Lượt Dedicated ghi 20/201 → 0/201 kỳ giới hạn CPU. Tải nền ảnh hưởng khả năng quy toàn bộ chênh lệch MSPT cho bản mod.

Zombie có 66/27.310 → 46/28.094 lần ngừng đột ngột trên các cặp tick còn giữ đích. Warden ghi 4 → 1 lần. Lính có 0 lần ở cả hai lượt. Dân làng có mặt và không di chuyển trong mẫu nửa đêm. Các số đếm này thay đổi theo vị trí và giao chiến từng lượt.

Bốn mốc thu gom rác toàn bộ khi khu vực đã dỡ, xen ba lượt quay lại đủ 176 UUID, ghi heap 170,32 → 162,66 MiB ở 2.19.1 và 171,96 → 164,64 MiB ở 2.20.0. Các số đo không cho thấy heap tăng dần qua ba chu kỳ. Chưa kiểm tra rò rỉ qua phiên chạy dài.

Mỗi kịch bản có một lượt theo từng JAR. Các số đo không bao gồm tải GPU phần cứng, nhiều máy khách hoặc sản xuất xây dựng và khai thác đang chạy. [Log, CPU, RAM và mẫu chuyển động](docs/test-reports/2.20.0/native-combat.md)

## Fabric 2.19.0 so với 2.18.0

Hai bản JAR chạy trên Minecraft Java 26.3, Temurin 25 và Fabric API 0.167.0+26.3. Trong từng phép so, sân Flat seed 42 dùng cùng tọa độ, sáu vật cản, 80 lính và 80 Zombie. Cả hai phe gây sát thương. Mỗi lượt đo 400 tick sau 240 tick làm nóng. Máy thử Linux có quota 4 vCPU và dùng Mesa llvmpipe 1.024 × 768 để đo FPS.

### Minecraft Client kết nối Dedicated Server

| JAR | TPS | MSPT trung bình | P50 (ms) | P95 (ms) | P99 (ms) | FPS trung vị | Kỳ bị giới hạn CPU |
|---|---:|---:|---:|---:|---:|---:|---:|
| `2.18.0` `df974903` | 20,002 | 11,150 | 9,199 | 24,150 | 48,846 | 10,0 (7–11, 19 mẫu) | 2/201 |
| `2.19.0` `d44982e6` | 20,000 | 16,403 | 11,630 | 38,709 | 134,485 | 9,0 (5–11, 19 mẫu) | 2/201 |

Giữa hai lượt, MSPT trung bình tăng 47,1% và P95 tăng 60,3%. Máy chủ ghi 1.254,6 MiB RSS trung vị, 40,8% CPU ở 2.18.0 và 1.232,9 MiB RSS trung vị, 59,6% CPU ở 2.19.0. Các số đo FPS phản ánh bộ dựng hình phần mềm trong một lượt đối chiếu.

### Dedicated Server có người quan sát nhúng

| JAR | TPS | MSPT trung bình | P50 (ms) | P95 (ms) | P99 (ms) | FPS trung vị | Kỳ bị giới hạn CPU |
|---|---:|---:|---:|---:|---:|---:|---:|
| `2.18.0` `df974903` | 19,998 | 13,836 | 11,069 | 29,009 | 68,113 | — | 25/197 |
| `2.19.0` `6d63ca03` | 20,002 | 9,068 | 7,859 | 12,903 | 39,048 | — | 0/196 |

Lượt máy chủ có người quan sát nhúng dùng bản dựng trước phát hành `6d63ca03`. Tải nền khác nhau giữa hai lượt. Kỳ bị giới hạn CPU là số kỳ mà cgroup ghi nhận bị bóp CPU trong cửa sổ lấy mẫu.

Rà soát bộ nhớ ghi nhận kho trống được giải phóng khi giải thể hoặc tiếp quản và dữ liệu theo dõi NPC được dỡ khi thực thể rời thế giới. Bộ đệm chuyển động phía Client dùng tham chiếu yếu. Các cửa sổ ngắn đo RSS và heap sau GC. Kết luận về rò rỉ bộ nhớ cần đo qua nhiều giờ và nhiều chu kỳ tải, dỡ khu định cư. [Log, mẫu FPS và dữ liệu GC](docs/test-reports/2.19.0/native-combat.md)

## Fabric 2.17.0 trong hai vương quốc đang giao chiến

Hàng đợi AI giải phóng tham chiếu thực thể khi dỡ chunk. Mục đã hủy không chiếm ngân sách 36 lượt xử lý lính mỗi tick. Lính cập nhật tốc độ khi có thể giữ lại tuyến đường cũ. Bỏ kiểm tra lãnh thổ ở các luồng sát thương và tương tác block thông thường. Âm thanh kim loại dùng ngân sách theo khu vực, thời gian và mỗi lính. Ca 80 lính trúng đòn cùng lúc ghi đúng một gói âm tại vùng thử và vẫn xử lý đủ 80 lượt sát thương. [GameTest](docs/test-reports/2.17.0/packaged-gametest.xml)

Phiên Minecraft Client và Dedicated Server dùng đúng JAR phát hành. Tám pha, mỗi pha 260 tick, ghi MSPT trung bình từ 30,65 đến 56,98 ms, P95 từ 64,72 đến 149,55 ms. Trong 38 lính theo dõi mỗi pha, 22–32 lính đổi vị trí ít nhất hai block. Cả tám pha có giao chiến và chuỗi tải lại chunk. Đây là các số đo quan sát của một phiên diễn ra trên máy thử dùng chung CPU. Trường TPS nội bộ bị loại do lỗi tính toán. Năm pha cuối có thêm ước tính từ đồng hồ ngoài, nằm trong khoảng 19,16–21,16 TPS. Phiên này chưa đo FPS hay so hiệu năng với phiên bản trước. [Nhật ký và bối cảnh phép thử](docs/test-reports/2.17.0/native-combat.md)

## Fabric 2.15.0 so với 2.14.0

Hai JAR phát hành dùng Minecraft Java 26.3, Temurin 25, Fabric API 0.167.0+26.3 và quota 4 vCPU. Mỗi lượt dùng sân phẳng seed 42 ở nửa đêm, cùng sáu cụm vật cản, vị trí xuất phát và trang bị. Đo 400 tick sau 240 tick làm nóng. Cả 80 bộ binh và 80 zombie đều sống, được mô phỏng và bật AI tại 20 lần lấy mẫu. Hai phe gây sát thương thực tế. Chỉ sân thử đặt lượng máu cao để giữ nguyên tải trong cả cửa sổ đo.

Các lượt đối chiếu dùng cùng lối giao chiến, trang bị và cấu hình. Các ca hộ tống, nhặt đồ mới ném và hoạt ảnh nghề nghiệp được kiểm tra riêng. Lượt đồ họa dùng Minecraft Client kết nối qua localhost và Mesa llvmpipe ở 1.024 × 768. [Kiểm thử chức năng](TEST_REPORT.md#fabric-2150-cho-minecraft-java-263)

### Dedicated Server

| Thứ tự chạy trong cặp | JAR | TPS | MSPT trung bình | P50 (ms) | P95 (ms) | P99 (ms) |
|---|---|---:|---:|---:|---:|---:|
| Cặp 1, lượt 1 | 2.14.0 | 20,011 | 8,359 | 7,625 | 13,776 | 20,240 |
| Cặp 1, lượt 2 | 2.15.0 | 20,001 | 8,944 | 7,401 | 12,383 | 37,557 |
| Cặp 2, lượt 1 | 2.15.0 | 20,003 | 7,886 | 7,345 | 11,053 | 13,041 |
| Cặp 2, lượt 2 | 2.14.0 | 19,999 | 9,125 | 7,711 | 11,836 | 30,243 |

Tính trung bình hai lượt mỗi JAR, MSPT giảm từ 8,742 xuống 8,415, khoảng 3,7%. P95 giảm trong cả hai cặp. P99 tăng ở cặp đầu và giảm ở cặp sau. Trong cặp đầu, G1 ghi một lần tạm dừng 6,156 ms ở 2.14.0 và một lần 186,100 ms ở 2.15.0. Ở cặp sau, G1 ghi một lần 270,253 ms ở 2.14.0. RSS trung vị từ 1.298,8 xuống 1.199,3 MiB ở cặp đầu và từ 1.279,3 lên 1.325,5 MiB ở cặp sau. [Nhật ký Dedicated, CPU, RSS và GC](docs/test-reports/2.15.0/dedicated-battle.txt)

### Dedicated Server có Minecraft Client

| Thứ tự chạy trong cặp | JAR | TPS | MSPT trung bình | P95 (ms) | P99 (ms) | FPS trung vị |
|---|---|---:|---:|---:|---:|---:|
| Cặp 1, lượt 1 | 2.14.0 | 20,002 | 10,767 | 19,044 | 47,523 | 11 (6–13) |
| Cặp 1, lượt 2 | 2.15.0 | 20,001 | 11,565 | 20,287 | 41,125 | 11 (6–13) |
| Cặp 2, lượt 1 | 2.15.0 | 20,003 | 14,533 | 36,658 | 81,188 | 10 (6–12) |
| Cặp 2, lượt 2 | 2.14.0 | 20,002 | 12,563 | 31,956 | 54,879 | 10 (4–12) |

FPS lấy từ Minecraft khoảng mỗi giây, với 19 mẫu mỗi lượt. FPS trung vị giữ nguyên theo từng cặp. MSPT trung bình tăng ở cả hai cặp, từ trung bình 11,665 lên 13,049, khoảng 11,9%. CPU máy khách giảm từ 115,9% xuống 112,5% ở cặp đầu và từ 112,9% xuống 111,5% ở cặp sau. RSS trung vị của máy khách tăng từ 1.489,4 lên 1.700,5 MiB ở cặp đầu rồi giảm từ 1.699,6 xuống 1.453,5 MiB ở cặp sau. Các lính đều dùng kiểu hiển thị bộ binh. Huy hiệu cá nhân được kiểm tra ở phiên chức năng. [Nhật ký đồ họa, FPS, CPU, RSS và GC](docs/test-reports/2.15.0/graphics-battle.txt)

### Rà soát chi phí và bộ nhớ

Lượt hộ tống chia lịch theo chu kỳ và dùng chung danh sách đe dọa ở gần từng người được bảo vệ. Việc nhặt trang bị chỉ tìm trong ba block và giãn thời điểm kiểm tra theo từng lính. Dữ liệu hoạt ảnh nghề nghiệp giữ tối đa hai động tác trên mỗi cư dân. Bộ đệm tư thế của máy khách dùng khóa yếu theo thực thể và bộ đệm màu huy hiệu giữ tối đa 32 màu mỗi lớp kết xuất.

Các truy vấn cục bộ vẫn tạo danh sách nếu có nhiều quái hoặc vật phẩm tập trung. Hàng đợi AI cũ giữ tham chiếu của lính vừa rời vùng tải đến khi mục hàng đợi được xử lý. Các lượt đo ngắn ghi nhận tải và bộ nhớ của sân này. Chưa đo mức sử dụng bộ nhớ qua nhiều giờ, qua nhiều lần tải và dỡ vương quốc, hoặc FPS trên GPU phần cứng.

## Fabric 2.10.0 so với 2.9.0

Hai JAR chạy tuần tự trên Minecraft Java 26.3, Temurin 25 và Fabric API 0.167.0+26.3 với quota 4 vCPU. Mỗi ca giao chiến giữ đủ 80 bộ binh và 80 Zombie trong cả hai lượt. Hai phe gây sát thương thực tế. Sân Flat seed 42 khóa ở nửa đêm, với cùng vật cản, điểm xuất phát và trang bị. Đo 400 tick sau 240 tick làm nóng.

### Trận chiến trên Dedicated Server

Dedicated Server dùng Fabric Loader 0.20.1, một người chơi thử nhúng và bộ binh qua cơ chế tuyển mộ và bổ nhiệm.

| JAR phát hành | TPS | MSPT trung bình | P50 (ms) | P95 (ms) | P99 (ms) |
|---|---:|---:|---:|---:|---:|
| `2.9.0` `8202c472` | 20,003 | 10,052 | 8,107 | 13,656 | 28,399 |
| `2.10.0` `b0bf6b75` | 20,008 | 9,923 | 8,219 | 13,719 | 57,050 |

MSPT trung bình giảm 1,3%, P95 tăng 0,5% và P99 tăng 100,9%. CPU 55,0% → 33,9%, RSS trung vị 1.318,6 → 1.267,1 MiB. Quota CPU ghi nhận 8 kỳ giới hạn (166,4 ms) → 0 kỳ giới hạn (0,0 ms). [Nhật ký giao chiến, CPU và GC](docs/test-reports/2.10.0/dedicated-battle.txt)

### Trận chiến có Minecraft Client kết nối

Máy khách Fabric Loader 0.20.0 kết nối localhost với Dedicated Server Loader 0.20.1. Hai tiến trình nạp cùng JAR. Máy khách dùng Mesa llvmpipe ở 1.024 × 768 và camera cố định. FPS lấy từ Minecraft khoảng mỗi giây. Cả 80 lính có kiểu hiển thị bộ binh.

| JAR phát hành | TPS | MSPT trung bình | P50 (ms) | P95 (ms) | P99 (ms) | FPS trung vị |
|---|---:|---:|---:|---:|---:|---:|
| `2.9.0` `8202c472` | 19,971 | 18,380 | 11,019 | 54,646 | 72,058 | 11,0 (6–13, 19 mẫu) |
| `2.10.0` `b0bf6b75` | 20,000 | 11,661 | 10,198 | 18,051 | 31,044 | 11,0 (8–12, 19 mẫu) |

MSPT trung bình giảm 36,6%, P95 giảm 67,0% và P99 giảm 56,9%. Máy chủ có CPU 57,0% → 42,6%, RSS trung vị 1.268,0 → 1.276,6 MiB. Máy khách có CPU 117,3% → 115,9%, RSS trung vị 1.450,5 → 1.483,1 MiB. Quota CPU ghi nhận 0 kỳ giới hạn (0,0 ms) → 0 kỳ giới hạn (0,0 ms). [Log và mẫu FPS](docs/test-reports/2.10.0/graphics-battle.txt)

### Ba vương quốc hoạt động đồng thời

Dedicated Server mở các bản sao độc lập của cùng thế giới Overworld seed 42 đã sinh. Ba quan sát viên nhúng lần lượt đứng ở thành Đồng bằng, Đầm lầy và Rừng taiga. Mỗi thành có 64 chunk đang tick ở cả hai đầu cửa sổ. Đặt thời gian ở giữa trưa, tắt sinh quái tự nhiên, dùng tầm nhìn 7 chunk và tầm mô phỏng 5 chunk. Sau khi nạp cả ba thành, làm nóng 360 tick rồi đo 600 tick. Hai lượt giữ đủ 240 lính, 139 dân thường và vua, 22 golem nâng cấp.

| JAR phát hành | TPS | MSPT trung bình | P50 (ms) | P95 (ms) | P99 (ms) |
|---|---:|---:|---:|---:|---:|
| `2.9.0` `8202c472` | 14,364 | 66,876 | 62,370 | 107,747 | 139,770 |
| `2.10.0` `b0bf6b75` | 18,327 | 52,028 | 48,983 | 79,725 | 102,447 |

MSPT trung bình giảm 22,2%, P95 giảm 26,0% và P99 giảm 26,7%. Máy chủ vẫn dưới nhịp mục tiêu 20 TPS. CPU 116,8% → 115,9%, RSS trung vị 1.414,2 → 1.442,2 MiB. Quota CPU ghi nhận 9 kỳ giới hạn (178,2 ms) → 0 kỳ giới hạn (0,0 ms). Heap sau Young/Mixed GC ghi nhận 327–331 MiB (15 lượt) → 335–342 MiB (18 lượt). [Danh sách thực thể và thông tin bản sao](docs/test-reports/2.10.0/multicity.txt)

### Bộ nhớ và bộ đệm

Bộ đệm điểm giường tối đa 256 chunk và làm mới mục đã hết hạn sau 100 tick khi được truy cập lại. Khi thực thể dân làng được dỡ, máy chủ xóa trạng thái tuyến đường tạm thời của thực thể đó. Mã dựng hình dùng khóa tham chiếu yếu theo dân làng và dùng lại tư thế trong cùng khung hình. [Lịch dân làng](src/main/java/dev/kingdomsofmc/fabric/medieval/settlement/CivilianSchedule.java) · [Dựng hình dân làng](src/client/java/dev/kingdomsofmc/fabric/client/KingdomVillagerRenderer.java)

100% CPU tương đương một nhân. Mỗi ca có một cặp trước và sau. Các mẫu RSS và G1 phản ánh những cửa sổ ngắn trên Linux. Chưa đo chuyên sâu GPU, nhiều máy khách đồ họa đồng thời hoặc heap qua nhiều chu kỳ tải và dỡ thành để xác định rò rỉ bộ nhớ.

## Fabric 2.9.0 so với 2.8.0

Hai JAR phát hành chạy tuần tự trên Minecraft Java 26.3, Java Temurin 25 và Fabric API 0.167.0+26.3. Môi trường Linux có quota 4 vCPU. Mỗi lượt dùng sân Flat seed 42, độ khó Normal và thời gian cố định ở nửa đêm. Trong từng loại phép đo, hai bản dùng cùng thiết lập vật cản, trang bị, vị trí và UUID. Mỗi lượt giữ đủ 80 lính và 80 Zombie, với sát thương thực tế ở cả hai phía. Bộ đo lấy 400 tick sau 240 tick làm nóng.

### Dedicated Server

Bộ binh đi qua quy trình tuyển mộ và bổ nhiệm trong vương quốc. Máy chủ Fabric Loader 0.20.1 dùng người chơi kiểm thử nhúng.

| JAR phát hành | TPS | MSPT trung bình | P50 (ms) | P95 (ms) | P99 (ms) |
|---|---:|---:|---:|---:|---:|
| 2.8.0 `6cdaf849` | 20,006 | 13,860 | 11,555 | 27,173 | 37,227 |
| 2.9.0 `8202c472` | 19,969 | 10,063 | 8,527 | 14,911 | 36,199 |

MSPT trung bình giảm 27,4%, P95 giảm 45,1% và P99 giảm 2,8%. CPU Java 49,9% → 35,2%, RSS trung vị 1.200,9 → 1.253,8 MiB. Một lần thu gom G1 trong mỗi lượt để lại 177 MiB heap ở bản 2.8.0 và 178 MiB ở bản 2.9.0. [Số liệu tick, CPU, RSS và thu gom rác](docs/test-reports/2.9.0/dedicated-battle.txt)

### Minecraft Client kết nối Dedicated Server

Máy khách Minecraft Fabric Loader 0.20.0 kết nối localhost với Dedicated Server Loader 0.20.1. Hai tiến trình nạp cùng JAR phát hành. Máy khách dựng hình bằng Mesa llvmpipe ở 1.024 × 768, giữ camera cố định và lấy FPS từ Minecraft khoảng mỗi giây. Đội hình 80 bộ binh có kiểu hiển thị lính. Ca đồ họa dùng đơn vị gán vai trò trực tiếp, chưa có hồ sơ huy hiệu cá nhân. Tầm nhìn và tầm mô phỏng của máy chủ đều là 5 chunk.

| JAR phát hành | TPS | MSPT trung bình | P50 (ms) | P95 (ms) | P99 (ms) | FPS trung vị |
|---|---:|---:|---:|---:|---:|---:|
| 2.8.0 `6cdaf849` | 20,000 | 10,786 | 9,712 | 17,011 | 29,726 | 12,0 (8–13, 19 mẫu) |
| 2.9.0 `8202c472` | 20,003 | 13,760 | 12,491 | 21,983 | 43,446 | 11,0 (9–12, 19 mẫu) |

MSPT trung bình tăng 27,6% và P95 tăng 29,2%. CPU máy chủ 41,0% → 47,8%, RSS trung vị 1.275,4 → 1.289,9 MiB. CPU máy khách 114,1% → 113,9%, RSS trung vị 1.482,7 → 1.479,9 MiB. 100% CPU tương đương một nhân. [SHA-256 và mẫu FPS](docs/test-reports/2.9.0/graphics-battle.txt)

### Sinh thành trong Overworld mới

Phép đo riêng trên Dedicated Server dùng Overworld thường seed 42 và một vương quốc tại tâm gần (496, −752). Tải theo thứ tự cố định 64 chunk chưa nạp đến trạng thái FULL mất 6,364 giây ở 2.8.0 và 5,973 giây ở 2.9.0, giảm 6,1% trong cặp lượt này. Cả hai lượt xác nhận có cấu trúc thành trong vùng đo. Thời gian bao gồm địa hình, công trình, ánh sáng và các chunk phụ thuộc. Hệ thống ghi nhận bốn kỳ bị giới hạn CPU ở lượt 2.8.0, tổng 278 ms, và không ghi nhận kỳ bị giới hạn ở lượt 2.9.0. [Nhật ký sinh chunk](docs/test-reports/2.9.0/worldgen.txt)

Không có kỳ bị hạn chế bởi quota CPU trong bốn cửa sổ đo chiến đấu. Lượt lập hồ sơ Java Flight Recorder riêng trên 2.8.0 ghi nhận xử lý AI, truy vấn thực thể, va chạm và tìm đường trong các mẫu luồng máy chủ. Mỗi phép đo so sánh có một lượt trước và một lượt sau. Chưa có số đo FPS trên GPU, nhiều người chơi hoặc RAM qua nhiều chu kỳ tải và dỡ thành. [Số mẫu JFR](docs/test-reports/2.9.0/jfr-baseline.txt)

## Fabric 2.7.0 so với 2.6.0

### Trận chiến có máy khách đồ họa

Hai JAR phát hành chạy lần lượt trên Minecraft Java 26.3, bằng Dedicated Server Fabric Loader 0.20.1 và một máy khách 0.20.0 qua localhost, cùng Fabric API 0.167.0+26.3. Máy ảo Linux dùng quota 4 vCPU trên Intel Xeon Platinum 8573C, Java Temurin 25.0.5.1+2 và trình kết xuất phần mềm Mesa llvmpipe ở 1.024 × 768. Khoảng nhìn và khoảng mô phỏng máy chủ đều là 5 chunk.

Sân Flat seed 42 có sáu vật cản, 80 bộ binh và 80 Zombie với cùng UUID, vị trí xuất phát, điểm nhìn và trang bị. Bộ binh có kiểu hiển thị lính, dùng kiếm kim cương thường. Zombie dùng kiếm sắt thường. Mỗi lượt khóa thời gian ở nửa đêm, tắt sinh quái ngẫu nhiên, làm nóng 240 tick rồi đo 400 tick thực. TPS dùng thời gian trôi, MSPT dùng thời gian xử lý từng tick và FPS dùng số do Minecraft báo trong cùng cửa sổ đo. Nhóm bộ binh được gán vai trò trực tiếp trên sân thử.

| JAR phát hành | Lính và Zombie | TPS | MSPT trung bình | P95 (ms) | P99 (ms) | FPS trung vị |
|---|---:|---:|---:|---:|---:|---:|
| 2.6.0 `417e698b` | 80 + 80 | 20,067 | 19,271 | 39,422 | 57,237 | 11 (19 mẫu) |
| 2.7.0 `16d7ca85` | 80 + 80 | 20,008 | 12,793 | 18,968 | 47,359 | 11 (19 mẫu) |

MSPT trung bình giảm khoảng 34% và P95 giảm khoảng 52% trong cặp lượt này. FPS trung vị giữ ở 11, với khoảng 8–13 ở 2.6.0 và 9–14 ở 2.7.0. Hai bản giữ đủ 160 thực thể và trang bị ở đầu và cuối mẫu. Cả hai cửa sổ đều có 0/202 kỳ bị giới hạn bởi quota CPU. Mốc 20,067 TPS được ghi trong cửa sổ ngắn, với nhịp mục tiêu 20 TPS. Phạm vi đo đồ họa là một trận và một máy khách kết xuất phần mềm. [SHA-256, số đo tick và các mẫu FPS](docs/test-reports/2.7.0/graphics-battle.txt)

### Trận chiến trên Dedicated Server

Phép đo riêng dùng 80 bộ binh đã qua luồng tuyển mộ và bổ nhiệm trong một vương quốc cùng 80 Zombie. Cả hai phe có thể gây sát thương. Hai lượt dùng cùng thiết lập, cùng trang bị, 240 tick làm nóng và 400 tick đo trên Dedicated Server Java 25, Loader 0.20.1. Người chơi thử kết nối nhúng trong máy chủ. Cả hai lượt giữ nguyên quân số ở hai đầu mẫu và quota CPU không giới hạn trong 201 kỳ quan sát mỗi lượt.

| JAR phát hành | Lính và Zombie | TPS | MSPT trung bình | P50 (ms) | P95 (ms) | P99 (ms) |
|---|---:|---:|---:|---:|---:|---:|
| 2.6.0 `417e698b` | 80 + 80 | 19,997 | 10,781 | 10,086 | 16,142 | 21,130 |
| 2.7.0 `16d7ca85` | 80 + 80 | 20,002 | 10,856 | 8,817 | 21,168 | 50,040 |

Hai lượt gần mức mục tiêu 20 TPS. MSPT trung bình tăng khoảng 0,7%, P50 giảm khoảng 13%, còn P95 và P99 tăng. Số lính có đường đi đang hoạt động đồng thời đạt đỉnh 76 ở 2.6.0 và 19 ở 2.7.0. Đây là số đo của một trận bộ binh đã tải trên Dedicated Server. [Số liệu gốc và mức sử dụng CPU](docs/test-reports/2.7.0/dedicated-battle.txt)

## Fabric 2.6.0 so với 2.5.1 trong trận chiến

Hai lượt chạy tuần tự trên Minecraft Java 26.3. Mỗi lượt dùng một Dedicated Server Loader 0.20.1 và một máy khách đồ họa Loader 0.20.0 cùng Fabric API 0.167.0+26.3. Cả hai tiến trình trong mỗi lượt nạp cùng JAR phát hành. Máy ảo Linux dùng quota 4 vCPU trên Intel Xeon Platinum 8573C, Temurin 25.0.5.1+2 và Mesa OpenGL kết xuất bằng phần mềm ở 1.024 × 768. Máy khách và máy chủ đều dùng tầm nhìn 5 chunk, máy chủ mô phỏng 5 chunk.

Sân thử Flat seed 42 đặt 80 bộ binh và 80 Zombie trong hai đội hình cố định với sáu vật cản. Bộ binh dùng kiếm kim cương thường, Zombie dùng kiếm sắt thường, cả hai nhóm không mặc giáp. Tắt sinh quái ngẫu nhiên, khóa thời gian ở nửa đêm, giữ nguyên camera và tăng máu để duy trì 160 thực thể. Bản 2.5.1 tắt nâng cấp trang bị xác sống để hai lượt có cùng đầu vào. Bản 2.6.0 bật chiến thuật Zombie mặc định.

Sau 240 tick làm nóng, bộ đo đọc thời gian xử lý từng tick trên máy chủ ở 400 tick tiếp theo. TPS tính theo thời gian trôi thực tế. Máy khách lấy FPS từ Minecraft trong cùng cửa sổ, tối đa một mẫu mỗi giây. Đây là một cặp lượt đo giao chiến phòng thủ, với AI chiến đấu của cả hai phía hoạt động. Ca này không phát lệnh hành quân nên không đo riêng chi phí của lệnh điều quân.

| JAR phát hành | Lính và Zombie | TPS | MSPT trung bình | P95 (ms) | P99 (ms) | FPS trung vị |
|---|---:|---:|---:|---:|---:|---:|
| 2.5.1 `65f09cac` | 80 + 80 | 19,988 | 16,427 | 29,482 | 70,698 | 11 (20 mẫu) |
| 2.6.0 `417e698b` | 80 + 80 | 20,003 | 14,758 | 24,175 | 42,439 | 7 (19 mẫu) |

Cả hai bản giữ xấp xỉ 20 TPS. Ở 2.6.0, MSPT trung bình giảm khoảng 10% và P95 giảm khoảng 18%. FPS trung vị giảm từ 11 xuống 7 trên máy khách kết xuất phần mềm. FPS dao động từ 9 đến 13 ở 2.5.1 và từ 6 đến 10 ở 2.6.0. Trong cửa sổ quan sát, quota CPU chưa giới hạn lượt 2.5.1 và giới hạn lượt 2.6.0 một lần trong 4,44 ms. Cả hai lượt giữ đủ quân số và đúng trang bị tại hai đầu mẫu. Đây là kết quả của một trận chiến và một cấu hình đồ họa. Chưa có số đo trên GPU hoặc với nhiều người chơi. [Số liệu gốc, SHA-256 và mẫu FPS](docs/test-reports/2.6.0/battle-performance.txt)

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
