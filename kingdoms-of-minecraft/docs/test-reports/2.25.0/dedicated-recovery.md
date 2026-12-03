# Kiểm thử khôi phục thi công trên Fabric Dedicated Server

Các lượt thử chạy trên Minecraft Java 26.3, Fabric Loader 0.20.1, Fabric API 0.167.0+26.3 và Java 25. Máy chủ độc lập mở các bản sao thế giới đã lưu từ 2.24.0. Một phiên người chơi Sinh tồn thử nghiệm giữ các chunk cần quan sát hoạt động. Bộ quan sát đóng gói riêng ghi tiến độ, UUID, vật liệu đã thanh toán và loại khối thực tế, sau đó yêu cầu máy chủ lưu và dừng bình thường. Từng lượt có quãng chạy theo tốc độ mặc định trước khi tăng tốc tick để quan sát chức năng. Các lượt này đo tiến độ theo tick trong thế giới.

## Xưởng làm cung tên sau khi thợ bị dỡ tải

Bản sao đầu vào có công trình đã thanh toán ở 133/138 bước, 129/134 vị trí đúng loại khối và 12 khối giàn giáo tạm. Trước lượt thử, thợ được đưa sang một chunk ở xa công trình trong bản sao riêng. Máy chủ lưu và dừng sau khi thực thể thợ bị dỡ tải. Xưởng vẫn giữ UUID công trình, UUID thợ, tiến độ và vật liệu dành riêng.

Sau khi mở lại từng bản sao giống nhau, phiên thử giữ chunk của thợ ngoài phạm vi mô phỏng 520 tick. Tiếp theo chỉ di chuyển người quan sát để tải chunk của thợ cùng công trường. Việc đi tới công trường và đặt các khối còn lại do AI xử lý.

| Bản thử | Phân công ở tick 520 khi thợ vắng mặt | Kết quả sau khi thợ được tải lại |
| --- | --- | --- |
| 2.24.0 | Danh sách thợ đã mất UUID. | Cùng thực thể được phân công lại, xưởng hoàn thành 138/138 bước. |
| 2.25.0 bản thử `cf2f4401` | Công trình giữ UUID cũ và giữ 133/138 bước. | Cùng thực thể tự tiếp tục, xưởng hoàn thành 138/138 bước. |
| 2.25.0 bản thử `ccd6fa60` | Công trình giữ UUID cũ, 133/138 bước, 12 giàn giáo và khoản vật liệu đã thanh toán. | Cùng thực thể tự đi tới, hoàn thành 138/138 bước và dỡ hết giàn giáo tạm. |
| JAR bàn giao 2.25.0 `381394af` | Công trình giữ UUID cũ, 133/138 bước, 12 giàn giáo và khoản vật liệu đã thanh toán. | Cùng thực thể tự đi từ chunk được tải lại đến công trường, hoàn thành 138/138 bước và dỡ hết giàn giáo tạm. |

Đối chiếu bản lưu cuối lượt của JAR bàn giao cho thấy đúng loại khối tại 134/134 vị trí. Thợ giữ UUID và 20 máu. Kho chung giữ nguyên số lượng vật phẩm, phần vật liệu đã thanh toán được dùng hết và máy chủ dừng bình thường. Tiến độ 138 bước bao gồm bốn bước chuẩn bị mặt bằng đã có từ bản lưu đầu vào.

## Tháp canh đang thi công

Hai bản sao khởi đầu tại 416/2.365 bước với cùng UUID công trình, UUID thợ và hai khối giàn giáo tạm. Trong cửa sổ 4.200 tick, 2.24.0 chỉ lên 418, rồi nhiều lần báo thiếu lối tiếp cận. Bản thử `cf2f4401` lên 438/2.365 và vẫn tiếp tục tìm đường. Số khối đúng loại trong thế giới trùng tiến độ ở cả hai lượt.

Sau khi dừng máy chủ và mở lại bản sao đã đạt 438 bước với `cf2f4401`, đồng hồ trong thế giới được giữ nguyên. Trong 18.500 tick tiếp theo, thợ nâng tiến độ lên 478 trước đêm, tạm ngừng theo lịch qua đêm rồi tự quay lại công việc sau bình minh. Cuối lượt, tháp đạt 507/2.365 bước và còn đang xây dựng. Cả 507 vị trí khớp loại khối gốc. UUID công trình và thợ giữ nguyên, thợ còn 20 máu. Mức giảm 79 gạch đá và 12 ván sồi trong phần vật liệu đã thanh toán khớp 91 vị trí mới qua hai lượt, còn kho chung dùng bốn bánh mì. Giàn giáo Vanilla của người chơi hiện diện suốt lượt. 66 khối giàn giáo tạm còn thuộc công trình cuối lượt.

Bản thử `ccd6fa60` và JAR bàn giao `381394af` mỗi bản mở một bản sao ở 416 bước và chạy liên tục trong 22.700 tick. Cả hai đạt 435 tại mốc 4.200 tick và 441 trước khi trời tối. Sau bình minh, AI tiếp tục chọn vị trí làm việc và đặt thêm hai khối. Công trình còn đang thi công tại 443/2.365 bước và thợ vẫn có lúc phải tìm lại đường tiếp cận. Trong bản lưu của JAR bàn giao, cả 443 vị trí khớp loại khối gốc, UUID công trình và thợ giữ nguyên, thợ còn 20 máu. Sổ vật liệu dành riêng giảm đúng 27 khối đã đặt gồm 21 gạch đá, ba đá cuội và ba ván sồi. Kho chung dùng một bánh mì và giàn giáo Vanilla của người chơi còn ở vị trí cũ.

| Bản thử | Tick quan sát | Bước lúc đầu | Bước lúc cuối | Khối giàn giáo tạm cuối lượt |
| --- | ---: | ---: | ---: | ---: |
| 2.24.0 | 4.200 | 416 | 418 | 2 |
| 2.25.0 bản thử `cf2f4401` | 4.200 | 416 | 438 | 31 |
| 2.25.0 bản thử `cf2f4401`, lượt mở lại qua đêm | 18.500 | 438 | 507 | 66 |
| 2.25.0 bản thử `ccd6fa60`, mốc đối chiếu | 4.200 | 416 | 435 | 38 |
| 2.25.0 bản thử `ccd6fa60`, cùng lượt qua đêm | 22.700 | 416 | 443 | 74 |
| JAR bàn giao 2.25.0 `381394af`, mốc đối chiếu | 4.200 | 416 | 435 | 38 |
| JAR bàn giao 2.25.0 `381394af`, cùng lượt qua đêm | 22.700 | 416 | 443 | 74 |

## Tệp và phạm vi xác nhận

Mã SHA-256 của bản đối chiếu 2.24.0 là `b2e7001f618ceac10d2fb35674994607f66151bc50f8715a474cb5362555ea33`. Hai bản thử 2.25.0 có SHA-256 `cf2f4401726d1e036e070f0e97c2f7a14c506c4f6b341a6e16ec45e916943940` và `ccd6fa60c1f6af11ac0c7b3a1dd28fae7943049c454839dc6a8590709182d462`. JAR bàn giao có SHA-256 `381394af2a670b00ece35008d4a54cc2d8b4bf3f0f4e5ce399d4dcbc59395f5d`. Kiểm thử Dedicated theo dõi trạng thái máy chủ, công trình và thực thể. Các ảnh chuyển động từ máy khách và giấc ngủ tại giường riêng không nằm trong lượt thử này. [Dữ liệu quan sát theo tick](dedicated-recovery.csv)
