# Kiểm thử phục hồi công trường trên Fabric Dedicated Server

Máy chủ chạy Minecraft Java 26.3, Fabric Loader 0.20.1, Fabric API 0.167.0+26.3 và JDK 25. Mỗi lượt dùng bản sao riêng của thế giới đã lưu. Một người chơi Sinh tồn cục bộ giữ các chunk đang quan sát. Bộ quan sát nằm trong JAR kiểm thử riêng và ghi vị trí các NPC qua từng tick.

## Mở lại thế giới với JAR mới nhất

JAR có SHA-256 `c3a0ee607eee67fd9684b2f4f248d440c0e031e91768aeb29087f4a2503f094c`. Máy chủ mở bản lưu giữa chừng với NPC cũ, tám bậc thang đã dựng, đúng 539 bước và lượng vật liệu đã trả. Bộ thử phá bậc `24, −53, 45` ở tick đầu. Thợ dựng lại bậc ở tick 40, lên mép giếng ở tick 81 và giữ 20 máu. Quãng dịch chuyển lớn nhất giữa hai tick là 0,307 block. Toàn bộ 12 bậc thang cứu hộ trong giếng đã được dỡ khi dừng.

Thợ dự bị thi công trong lúc thợ ban đầu thoát hiểm. Các mẫu ở tick 250 đến 1.750 ghi UUID của thợ dự bị, rồi thợ ban đầu trở lại trước mẫu tick 2.000. Tháp đạt 591/2.365 bước ở tick 2.500. Nhật ký đối chiếu 52 khối đặt thêm với mức giảm 47 gạch đá và 5 ván sồi từ phần vật liệu đã trả. Cả hai thợ giữ 20 máu.

## Mở lại thế giới với bản tích hợp d146cae8

JAR có SHA-256 `d146cae8f2b003e4bbc5c2ffdb779865643ad7ee106024674e2cde82cfa96f9e`. Máy chủ mở bản lưu lúc thợ đang leo với đúng UUID của NPC gặp nạn, tám bậc vật lý, 539 bước đã xây và phần vật liệu đã trả. Sau khi bộ thử phá bậc ở `24, −53, 45`, thợ đặt lại bậc ở tick 38 và lên bờ ở tick 79. Quãng dịch chuyển lớn nhất giữa hai tick liên tiếp là 0,319 block. Đến tick 2.500, cả 12 bậc đã được dọn.

Thợ dự bị tiếp nhận công trình trong lúc thợ cũ thoát hiểm. Nhật ký ghi thợ dự bị đặt thêm 45 khối tính đến tick 1.750, sau đó thợ ban đầu trở lại làm việc. Mỗi mẫu có một UUID thi công và cả hai NPC giữ 20 máu. Tháp đạt 594/2.365 bước ở tick 2.500, khớp 55 khối đặt thêm và mức giảm trong phần vật liệu đã trả gồm 50 gạch đá, 4 ván sồi và 1 đá cuội.

## Kết quả trên bản tích hợp 2.27.0

SHA-256 của JAR là `c750c0df23867b1c722234aa4914aabd84a2d7e09386a823a933d0d3a19e2275`. Thử trên bản lưu tháp canh đã thanh toán 539/2.365 bước. Giếng thử sâu 12 block nằm ngoài phạm vi bản thiết kế. Trước khi mở nền, hiệu ứng Rơi chậm được dùng để giữ an toàn cho NPC trong cú rơi có chủ ý.

| Kịch bản Dedicated | Kết quả |
|---|---|
| Rơi từ Y −48 xuống Y −60 khi mở nền ở tick 80 | Thợ tự dựng bệ đỡ và 12 bậc thang, đến mép Y −48 ở tick 370 và giữ 20 máu. Đến tick 2.500, tháp tăng 539 → 556/2.365 bước và không còn bậc thang cứu hộ trong giếng. |
| Lưu và dừng máy chủ giữa lúc leo | Máy chủ dừng bình thường ở tick 230. Thợ vẫn ở dưới mép giếng, tám bậc đã tồn tại trong thế giới và công trường giữ 539 bước cùng lượng vật liệu còn lại. |
| Mở lại checkpoint rồi phá một bậc | Máy chủ mở đúng thợ cũ, 539 bước và phần vật liệu đã dành riêng. Bộ thử phá bậc `24, −53, 45` ở tick đầu. Thợ dựng lại đúng bậc ở tick 7, ra khỏi giếng ở tick 78, giữ 20 máu và dọn hết bậc thang cứu hộ trong giếng. Tháp tăng đến 561/2.365 bước ở tick 2.500. |

Quãng dịch chuyển lớn nhất giữa hai tick liên tiếp là 0,450 block trong lượt rơi và 0,444 block trong lượt mở lại. Số bước tiến triển khớp với số vị trí xây thật trong thế giới.

## Tái hiện lỗi thợ rơi xuống giếng

Công trường tháp canh đã thanh toán và lưu 539/2.365 bước, khớp 539 vị trí xây theo bản thiết kế. Cùng một UUID thợ xây được giữ qua các lượt. Bộ kiểm thử tạo giếng thẳng đứng sâu 12 block bên ngoài phạm vi bản thiết kế, đặt NPC lên nền thử ở Y −48 và mở nền ở tick 80. Trọng lực của Minecraft đưa thợ xuống Y −60. Hiệu ứng Rơi chậm trong khâu thử giúp quan sát phục hồi với 20 máu ban đầu. Từ lúc mở nền, bộ thử chỉ quan sát NPC và quy trình dựng, leo, di chuyển vật lý.

| JAR | Kết quả ở tick 2.500 |
|---|---|
| 2.26.0 `5e5ec21d` | Thợ vẫn trong giếng, đã dùng tới 28 đoạn giàn tre tạm và chưa đặt thêm khối tháp. |
| Bản tích hợp 2.27.0 `a216ae4d` | Hệ thống phát hiện thợ rơi và chọn được tuyến thang lên mép giếng. Thợ lặp trạng thái chuẩn bị đặt bậc đầu tiên, giữ nguyên vị trí dưới đáy và chưa đặt thêm khối tháp. |

Ở bản tích hợp, dấu vết phía máy chủ ghi đích hạ cánh tại `24, −48, 46`. Điểm đứng tại đáy nằm sát vách và hộp va chạm của NPC đè lên mặt thang đầu tiên. Việc đặt thang bị từ chối đúng theo kiểm tra va chạm. Thợ thử chuyển sang bước leo dù bậc đầu chưa tồn tại, khiến chu kỳ dựng thang hết thời gian mà NPC chưa đổi điểm đứng. Kiểm thử này xác nhận riêng lỗi tiếp cận bậc đầu tiên.

## Lượt thử bản tích hợp trước khi đóng gói

JAR tích hợp `10c8a25d43727c4eb19218405a9670fff3351dd86dd0fe392d161191a4d23c93` đạt lại tình huống rơi và leo với cùng số bước. Hai bản sao của checkpoint giữa chừng giữ đúng thợ, tiến độ và vật liệu đã trả. Trong bản sao nguyên vẹn, thợ ra khỏi giếng ở tick 58. Trong bản sao có bậc bị phá, thợ dựng lại bậc ở tick 36 và ra khỏi giếng ở tick 77. Cả hai đạt 561/2.365 ở tick 2.500 và dọn hết bậc thang cứu hộ trong giếng.

Các lượt kiểm tra hành vi tăng tốc tick để quan sát các bước xây dựng và phục hồi.

## Đo TPS, MSPT và tiến độ trên cùng bản lưu

Các lượt độc lập dùng bản lưu tháp canh đã xây 416/2.365 bước với một thợ. Bộ thử phá cùng đoạn giàn ở tick 1. Mỗi lượt làm nóng 120 tick, đo 500 tick theo nhịp thông thường rồi tăng tốc đến tick 6.200. Các máy chủ chạy riêng với cùng cấu hình JVM. Bộ đếm cgroup ghi 0/250 kỳ giới hạn CPU trong mỗi cửa sổ đo.

| JAR | TPS | MSPT | P95 (ms) | CPU luồng chính (ms/tick) | Heap cuối cửa sổ (MiB) | Tiến độ trong cửa sổ | Tiến độ ở tick 6.200 |
|---|---:|---:|---:|---:|---:|---:|---:|
| 2.26.0 `5e5ec21d` | 20,001 | 2,314 | 3,670 | 2,248 | 195,00 | 417 → 421 | 446/2.365 |
| 2.27.0 `c3a0ee60` | 20,003 | 3,034 | 5,729 | 2,904 | 223,50 | 416 → 419 | 435/2.365 |
| Bản tích hợp `d146cae8` | 20,002 | 3,059 | 5,260 | 2,957 | 203,00 | 416 → 419 | 505/2.365 |

Trong lượt đo của JAR `c3a0ee60`, TPS giữ khoảng 20, MSPT cao hơn 2.26.0 là 0,720 ms và P95 cao hơn 2,059 ms. Sau khi đoạn giàn bị phá, 2.26.0 đặt tiếp khối sau 56 tick và `c3a0ee60` sau 137 tick. Lần lượt có 30 và 19 khối mới được đặt đến tick 6.200. Cả hai thợ giữ 20 máu. Bản 2.26.0 còn thi công khi dừng. JAR `c3a0ee60` báo thiếu lối tiếp cận ở mốc kết thúc, với tiến độ đã lưu và giàn Vanilla vẫn còn.

Trong lượt đo bản tích hợp `d146cae8`, thợ giảm từ 20 xuống 15 máu giữa mẫu tick 2.500 và 2.750, sau đó tiếp tục xây và giữ 15 máu đến khi dừng. Kết quả hiệu năng giới hạn ở một công trường, một thợ và một lượt đo mỗi JAR. FPS của client chưa được đo.

## Chẩn đoán lần rơi trên giàn ở công trường tháp

Lượt lặp trên JAR tích hợp `d146cae8`, cùng bản lưu và cùng đoạn giàn bị phá ghi nguồn sát thương `fall` ở tick 2.648. Đoạn giàn ngay chân thợ vẫn tồn tại khi bắt đầu rơi. Điểm đứng bị treo trên khoảng trống, trong khi bộ điều khiển leo kết thúc và chưa có lệnh xuống an toàn. Trong suốt lần rơi, X và Z giữ nguyên. NPC chạm một đoạn giàn thấp hơn ở Y −58 và mất 5 máu.

| Tick | Y của thợ | Trạng thái |
|---:|---:|---|
| 2.631 | −50,00 | Đang leo, có giàn tại chân và khoảng trống bên dưới. |
| 2.632 | −50,00 | Trạng thái leo vừa kết thúc. Máy chủ chưa giao lệnh đi xuống. |
| 2.633 | −50,00 | Vận tốc hướng xuống tăng khi đoạn giàn tại chân vẫn còn. |
| 2.634 | −50,08 | Chân đã ở dưới đoạn giàn và tiếp tục rơi. |
| 2.648 | −58,00 | Chạm đoạn giàn bên dưới và còn 15 máu. |

## Lượt chạy dài bản c3a0ee60 sau khi sửa chuyển trạng thái leo

Từ bản lưu 416/2.365 bước, bộ thử phá cùng đoạn giàn ở tick 1. Thợ đặt tiếp khối sau 52 tick, đạt 436/2.365 trong 6.200 tick, giữ 20 máu và giữ nguyên giàn Vanilla. Tại mốc tương ứng với cú rơi trong lượt cũ, thợ ở trên nền cỏ Y −60. Lượt chạy tự nhiên này chưa đi qua cùng điểm bắc giàn treo và kết thúc khi công trường báo thiếu đường tiếp cận.

Trong lượt chẩn đoán riêng trên đúng JAR `c3a0ee60`, thợ tự leo tới đoạn giàn treo ở `20, −50, 43`, đúng vị trí xảy ra lần rơi của bản trước. Bộ thử đặt thời hạn của nhiệm vụ leo về tick hiện tại một lần, khi bên dưới còn ít nhất ba ô trống. Mọi chuyển động sau đó do AI thi công xử lý.

| Tick | Quan sát |
|---:|---|
| 2.530 | Thợ đang leo tại Y −49,11 khi bộ thử làm hết hạn nhiệm vụ leo. |
| 2.531–2.532 | Hệ thống giữ thợ trên đoạn giàn tại Y −49,22. Vận tốc dọc về 0. |
| 2.539–2.543 | Hệ thống chuyển sang trạng thái đi xuống và chọn tuyến thoát qua các đoạn giàn nối nhau. |
| 2.560 | Thợ đi trên tuyến thoát ở Y −50 và giữ 20 máu. |
| 6.200 | Thợ ở gần lối thấp hơn tại Y −59 và vẫn còn 20 máu. Tháp đạt 435/2.365 bước, báo thiếu đường tiếp cận ở cuối lượt. |

Lượt tiêm lỗi kiểm tra đúng trường hợp hết hạn nhiệm vụ trên đoạn giàn treo. Trong lượt này, bộ quan sát không ghi nhận mất máu.
