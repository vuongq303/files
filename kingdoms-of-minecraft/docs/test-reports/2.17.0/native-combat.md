# Giao chiến tại hai vương quốc trên Fabric 2.17.0

Minecraft Java 26.3 chạy trên Temurin 25 và Fabric API 0.167.0+26.3. Dedicated Server dùng Loader 0.20.1, Client đồ họa dùng Loader 0.20.0 và OpenGL llvmpipe. Cả hai nạp JAR 2.17.0 có SHA-256 `5d1c23f9545f9594cc6a132abe9f91d9a4d6c14a206ff58782875859dc6c6808` và thoát mã 0. [Nhật ký phép thử](native-combat-evidence.txt)

## Kịch bản

Dùng một bản sao của thế giới seed 42 đã lưu từ bản trước. Vương quốc A có tâm `(496, 77, -752)` và B có tâm `(1488, 64, 976)`. Ở mỗi mốc đo, vùng hiện tại nạp 137 cư dân theo hồ sơ vương quốc, gồm 12 lính hoàng gia còn sống. Một Client Minecraft kết nối qua localhost và di chuyển giữa hai thành ở chế độ Spectator. Khóa đồng hồ ở giữa trưa hoặc nửa đêm theo từng pha. Mỗi pha làm nóng 80 tick sau khi các thực thể cần theo dõi đã nạp rồi chạy 260 tick giao chiến. Mỗi thành trải qua hai pha ban ngày và hai pha ban đêm.

Tắt sinh quái ngẫu nhiên trong bản sao và đưa vào từng vùng ba đợt, mỗi đợt 12 Skeleton hoặc Zombie. Sau khi xuất hiện, chúng tự tìm đường, tấn công và bị đánh trả thông qua AI đang chạy. Đo riêng sát thương có nguồn `player_attack` bằng lời gọi `hurtServer` chuẩn từ nhân vật quan sát, trước đợt đầu của mỗi pha. Bài thử cũng gửi một đòn có nguồn từ lính hoàng gia cùng vương quốc vào vua. Giữ nguyên máu tối đa, trang bị và chức vụ của cư dân.

## Kết quả

- Tất cả 32 đòn thử từ người ngoài làm giảm máu của vua, lính hoàng gia, dân làng hoặc Warden tại cả hai thành. Cả tám đòn cùng vương quốc vào vua đều giữ nguyên máu. Mỗi lần thử với vua vẫn có 12 lính hoàng gia còn sống. Hai vua giảm lần lượt từ 20 xuống 16, 12, 8 và 4 máu qua bốn pha của mỗi thành.
- Đã quan sát sự kiện Fabric dỡ rồi nạp lại cho đủ tám UUID theo dõi, gồm vua, lính hoàng gia, dân làng và Warden ở mỗi thành. Client vào game một lần. Đối tượng `ServerPlayer` giữ nguyên qua cả tám pha. Sau khi quay lại từng thành, đòn thử vẫn gây mất máu và hai bên tiếp tục giao chiến.
- Cả tám pha đều ghi nhận sát thương AI hai chiều. Tổng cộng 108 lần quái gây sát thương cho cư dân, 373 lần quân phòng thủ gây sát thương cho quái và 285 quái chết trong 288 quái đã sinh. Warden vừa nhận vừa gây sát thương trong lượt đo. Từng pha có 22–32 trong số 38 lính được lấy mẫu di chuyển ít nhất 2 block.

| Pha | Lượt quái gây sát thương | Lượt quân phòng thủ gây sát thương | Lính di chuyển ≥2 block | MSPT TB | P95 (ms) | TPS quan sát |
|---|---:|---:|---:|---:|---:|---:|
| A ngày 1 | 14 | 44 | 31 | 43,613 | 96,885 | — |
| A đêm 1 | 13 | 47 | 22 | 56,976 | 133,711 | — |
| B ngày 1 | 14 | 47 | 24 | 49,335 | 149,545 | — |
| B đêm 1 | 13 | 48 | 31 | 31,021 | 88,006 | 19,16 |
| A ngày 2 | 13 | 45 | 29 | 33,838 | 65,334 | 19,87 |
| A đêm 2 | 8 | 38 | 23 | 38,932 | 79,616 | 20,00 |
| B ngày 2 | 21 | 56 | 32 | 30,652 | 64,718 | 21,16 |
| B đêm 2 | 12 | 48 | 27 | 42,820 | 114,936 | 19,60 |

MSPT tính từ thời gian từng tick giữa hai sự kiện server của Fabric. Trường TPS bên trong đầu dò dùng phép chia nguyên và bị loại khỏi bảng. TPS cho năm pha cuối được ước tính độc lập từ đồng hồ đơn điệu của tiến trình theo dõi log. Giá trị ngắn 21,16 phản ánh nhịp bắt kịp tick hoặc sai số của cửa sổ quan sát. Máy chạy dùng chung tài nguyên với các phép kiểm thử khác. Số đo phản ánh tải của kịch bản này và chưa có đối chứng để kết luận về mức tăng hiệu năng. [Dữ liệu gốc và số đo đồng hồ ngoài](native-combat-evidence.txt)

## Đối chiếu ngắn trên 2.16.0

Dedicated Server 2.16.0 có SHA-256 `e7cb71701731cab686849f4a6b31fc36d32261c0d79d803ab3bb1915dab74a77` đọc bản sao riêng của cùng thế giới. Máy chủ nạp hai khu vực vua và thử 4 sát thương `mob_attack` từ Skeleton không thuộc vương quốc vào đúng hai UUID vua. Cả hai vua có cờ `Invulnerable=0b` nhưng lệnh sát thương báo `Target is invulnerable to the given damage type` và mỗi vua vẫn giữ 20 máu. Đây là phép thử ngắn trên Dedicated dùng nguồn đòn quái. Lượt 2.17.0 dùng nguồn người ngoài cho kiểm tra theo UUID và dùng quái tự chiến đấu trong tám pha. [Nhật ký đối chiếu](native-combat-evidence.txt)
