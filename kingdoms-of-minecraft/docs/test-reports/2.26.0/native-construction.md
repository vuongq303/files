# Thi công trên Fabric Dedicated Server

Thử trên Minecraft Java 26.3, Fabric Loader 0.20.1, Fabric API 0.167.0+26.3 và JDK 25. Mỗi lượt chạy trên bản sao riêng của thế giới đã lưu. Một phiên người chơi Sinh tồn cục bộ giữ các chunk đang quan sát. Bộ đo nằm trong JAR kiểm thử riêng và gọi các API máy chủ thực tế. Thời gian trong thế giới được giữ ở buổi trưa để mọi thợ đủ điều kiện làm việc.

## Kết quả trên JAR bàn giao

SHA-256 là `5e5ec21d8bb36ffbc01ce009cb6a94839bce519438959cc5cb6eba36b58fe88e`. Hai lượt Dedicated khởi động thành công và lưu dữ liệu khi dừng.

| Kịch bản | Tiến độ đầu lượt → cuối lượt | Kết quả |
|---|---|---|
| Mở đúng bản lưu đã gây hai cú rơi | Tháp 509 → 539/2.365 sau 3.200 tick | Giữ đúng UUID, 51 đoạn giàn và vật liệu đã dành riêng lúc mở. Thợ tiếp tục đặt 30 khối thật, leo tới Y −39 và giữ 20 máu. Xưởng đã hoàn thành trước đó giữ nguyên trạng thái. |
| Mở bản lưu cũ có hai thợ chung công trình, phá đoạn giàn ở tick 1 | Tháp 416 → 446/2.365, xưởng 0 → 117/134 sau 6.200 tick | Một thợ cho mỗi công trình, đúng hai UUID cũ. Tháp đặt tiếp sau 36 tick kể từ lúc giàn bị phá. Hai thợ đều giữ 20 máu, giàn Vanilla còn nguyên. Hai công trình vẫn đang thi công khi dừng. |

Bộ kiểm thử Fabric của nhóm xây dựng, giàn giáo, tuyển dụng và phân công đạt 34/36 trên cùng JAR. Năm ca xưởng từng hết thời hạn ở bản tích hợp trước đều đạt trong nhóm kiểm thử này. Ca tháp cao và mỏ sâu vẫn chưa đi hết số bước trong thời hạn. Kết quả qua các cảnh xây dựng có thể khác nhau, như xưởng trong lượt Dedicated ở trên vẫn còn 17 bước. [Kết quả GameTest của JAR bàn giao](packaged-gametest.xml)

## Dữ liệu đầu vào của ca nâng cấp

Máy chủ 2.25.0 mở thế giới có tháp canh đã thanh toán và đã xây 416/2.365 bước. Trong bản sao chuẩn bị, NPC thứ hai được đưa vào vương quốc và đặt trên nền thoáng. Bộ điều phối 2.25.0 tự phân công cả hai vào tháp. Máy chủ lưu và dừng bình thường. Tệp lưu cũ ở định dạng 4 có hai UUID, hai đoạn giàn tạm và phần vật liệu đã trả tiền. Cùng thế giới còn có một xưởng làm cung tên đã trả đủ vật liệu và đang tạm dừng.

Sau khi mở bản sao bằng 2.26.0, bộ kiểm thử gọi thao tác tiếp tục xưởng từ hệ thống quản lý hiện có. Một tick sau khi bắt đầu quan sát, máy chủ phá đoạn giàn ở `20, -58, 43`. Thợ tự đi lại, leo và đặt khối bằng AI. Lượt thử không điều khiển vị trí thợ sau khâu chuẩn bị.

## Bản tích hợp thử đầu tiên

JAR thử có SHA-256 `e8a78c34c7a9a83961d3e79655f1f93fb7d3394d429e04dab9370422e6e090d7`. Tháp giữ UUID của thợ cũ và cả 416 bước sau khi mở dữ liệu. Sau khi giàn bị phá, tháp đặt thêm khối sau 27 tick. Thợ thứ hai nhận xưởng và xây đủ 134/134 bước sau 4.077 tick, trong lúc thợ thứ nhất vẫn xây tháp bằng giàn thật.

Tại mốc 8.800 tick, tháp đạt 515/2.365 bước và còn báo thiếu lối tiếp cận. Có 515 vị trí mang đúng loại khối theo bản thiết kế. Phần vật liệu trả trước của tháp giảm đúng 99 khối gồm 80 gạch đá, 13 ván sồi và 6 đá cuội. Cả hai thợ giữ 20 máu và giàn Vanilla có sẵn vẫn còn. Bản lưu sau thử ở định dạng 5, giữ 37 đoạn giàn thuộc tháp và giữ đúng một UUID trong mỗi dự án. Xưởng hoàn tất có 0 đoạn giàn tạm.

## Bản tích hợp thử thứ hai và mở lại máy chủ

JAR thử này có SHA-256 `ece8c1c167e2f614563559a65aa1975df2d5627a7573e2d88e1f096d3c3e552b`. Từ cùng bản lưu định dạng 4, tháp giữ đúng thợ cũ, 416/2.365 bước, hai đoạn giàn và toàn bộ vật liệu đã dành riêng. Sau khi đoạn giàn bị phá, thợ đặt tiếp khối sau 31 tick. Xưởng vẫn hoàn thành 134/134 sau 4.077 tick với UUID của thợ thứ hai.

Khi dừng máy chủ ở mốc 6.600 tick, tháp đạt 509/2.365 bước và có 509 vị trí đúng loại khối, còn 60 đoạn giàn tạm. Trong lượt này, thợ ở tháp giảm từ 20 xuống 10 máu giữa các mẫu ở tick 5.750 và 6.000. Hai mẫu ghi vị trí lần lượt là `20, -46, 42` khi đầy máu và `17, -60, 35` sau khi mất máu. Thợ xưởng giữ 20 máu.

Lượt mở lại cùng JAR ghi đúng UUID, 509 bước, 60 giàn tạm và phần vật liệu còn lại. Sau thêm 3.600 tick, cùng thợ đạt 550/2.365 bước, 550 vị trí đúng loại khối và không mất thêm máu. Xưởng giữ trạng thái hoàn thành. Tháp vẫn đang thi công khi kết thúc quan sát.

Lượt lặp lại trên đúng JAR thứ hai ghi nguồn sát thương là `fall` ở tick 5.904. Khi chuyển từ dựng giàn sang tìm đường, thợ đứng trong đoạn giàn treo có khoảng trống bên dưới. Nhiệm vụ mới ghi đích đi bộ, trong khi chưa có lối xuống được giao. Vận tốc rơi bắt đầu từ tick 5.885. Tọa độ ngang vẫn giữ nguyên đến khi thợ chạm đá cuội ở Y −59 và mất 10 máu. Đoạn giàn bị phá có chủ ý ở tick 1, còn sự cố này xảy ra hơn 5.800 tick sau đó.

| Tick | Y của thợ | Trạng thái | Giàn tại chân | Máu |
|---:|---:|---|---|---:|
| 5.883 | −46,00 | Đang dựng giàn và giữ vị trí | Có | 20 |
| 5.884 | −46,00 | Tìm đường, mới nhận đích đi bộ | Có | 20 |
| 5.886 | −46,08 | Bắt đầu rơi | Không | 20 |
| 5.904 | −59,00 | Chạm nền đá cuội | Không | 10 |

## Bản tích hợp thử thứ ba và đường đi sau khi tải lại

SHA-256 của JAR thử này là `ee85d9a524b4c9aa7dab8fc033dbd3411f9e281cd4b4a1d3d9e432749b5f8358`. Lượt chạy từ cùng tệp cũ đến 6.200 tick xây 416 → 509 bước, đặt tiếp khối sau 34 tick kể từ lúc giàn bị phá và giữ đủ 20 máu cho cả hai thợ. Xưởng độc lập hoàn thành 134/134 ở tick 4.077. Khi đóng máy chủ, tháp có 51 khối giàn tạm, tiến độ và vật liệu dành riêng khớp 509 vị trí đã xây.

Lượt mở lại giữ cùng UUID, 509 bước, toàn bộ vật liệu chưa dùng và 51 đoạn giàn. Lượt này phát hiện hai đường đi bộ thiếu an toàn. Ở tick 41, thợ đi từ lối đá cuội ở Y −42 tới đích danh nghĩa ở Y −44, trượt qua phía ngoài điểm đặt chân và rơi xuống Y −59, còn 6 máu. Ở tick 2.367, thợ đứng trên giàn nhận đường đi bộ tới một điểm thấp hơn, rơi thêm và còn 4 máu. Nhật ký xác nhận cả hai nguồn sát thương đều là `fall`. Tháp tiến đến 537/2.365 bước sau 3.200 tick và vẫn đang thi công.

## Lượt xác nhận sau khi sửa hai trường hợp rơi

JAR có SHA-256 `1013d6e7a1391cd8f9f6b50ea66d5902021d0e228b73360f3952839a231f7faa`. Máy chủ mở đúng bản sao đầu vào đã gây hai cú rơi trong lượt trước. Bản lưu có 509/2.365 bước, 51 đoạn giàn, cùng UUID và phần vật liệu chưa dùng như lần trước. Trong 3.200 tick, thợ tự đặt thêm 30 khối, đạt 539/2.365 bước ở 539 vị trí vật lý đúng loại. Cả hai thợ giữ đủ 20 máu xuyên suốt. Đối chiếu vật liệu tháp ghi đúng mức giảm 9 đá cuội, 10 ván sồi và 11 gạch đá. Tháp đang thi công lúc dừng, với 62 giàn tạm còn thuộc công trình. Giàn Vanilla giữ nguyên.

Lượt độc lập trên cùng JAR mở lại tệp cũ 416 bước có hai người được phân công, rồi phá đúng đoạn giàn cũ. Hai UUID được phân vào hai công trình khác nhau. Tháp đặt tiếp khối sau 38 tick và đạt 452/2.365 bước sau 6.200 tick, với 452 vị trí vật lý đúng loại. Xưởng đạt 127/134 bước và đang báo bị chặn ở cuối lượt. Hai thợ giữ đủ máu. Lượt sửa này bảo đảm an toàn trong các đường thử trên, với tiến độ thấp hơn lượt thử trước trên cùng bản lưu khi cả hai công trình đang làm đồng thời.

## Bản tích hợp thử thứ năm

SHA-256 của JAR là `60854fc4151dd429382b36500e902ed46ee69ded13dbd615f62211efd493a0bc`. Xác nhận trên hai bản sao với các mục tiêu khác nhau.

| Kịch bản | Đầu lượt | Cuối lượt | Kết quả |
|---|---|---|---|
| Mở đúng bản lưu đã gây hai lần rơi | 509/2.365 bước, 51 đoạn giàn, thợ ở trên cao | 540/2.365 bước, sau 3.200 tick | Cùng UUID đặt thêm 31 khối thật và giữ 20 máu suốt lượt. Xưởng giữ trạng thái hoàn thành. Tháp báo thiếu lối tiếp cận ở cuối lượt. |
| Mở tệp cũ có hai thợ chung công trình, phá giàn rồi cho chạy hai công trình | Tháp ở 416/2.365. Xưởng đã trả đủ vật liệu và có 0/134 bước. | Tháp đạt 455/2.365 sau 6.200 tick. Xưởng đạt 134/134 ở tick 4.272. | Một UUID trên mỗi công trình. Tháp đặt tiếp sau 43 tick kể từ lúc đoạn giàn bị phá. Xưởng dỡ hết giàn tạm khi hoàn thành. |

Trong lượt thứ hai, thợ trên tháp mất 1 máu do một lần rơi ở tick 4.734. Thợ tiếp tục công việc sau khi hạ thấp độ cao. Theo dấu chuyển động cho thấy thợ đã chạm gờ ở Y −52 từ Y −51 rồi trượt ngang khỏi mép trong lúc đường đi bộ vừa kết thúc, rơi tiếp xuống Y −56. Ca này còn rủi ro khi đi qua gờ hẹp. Lượt mở lại ở trên đã vượt hai mốc từng gây mất 14 và 2 máu trên bản thử mà không ghi nhận sát thương. Cả hai lượt giữ giàn Vanilla nguyên vị trí.

## Đối chiếu tốc độ máy chủ và tiến độ

Hai lượt đo chính dùng cùng bản sao tháp 416/2.365 bước với một thợ, cùng thông số JVM và cùng tình huống phá đoạn giàn ở tick 1. Mỗi lượt làm nóng 120 tick rồi đo 500 tick thực ở nhịp 20 TPS. MSPT đo từ đầu tick đến lúc bắt đầu bộ quan sát cuối tick. P95 là thời gian tick ở phân vị 95. Giai đoạn chạy nhanh sau đó dùng để kiểm tra tiến độ đến mốc 6.200 tick.

| Bản | TPS | MSPT | P95 (ms) | CPU luồng chính (ms/tick) | Heap ở cuối cửa sổ (MiB) | Tiến độ trong 500 tick đo | Tiến độ ở tick 6.200 |
|---|---:|---:|---:|---:|---:|---:|---:|
| 2.25.0 `381394af` | 20,001 | 3,009 | 5,244 | 2,919 | 205,50 | 416 → 419 | 431/2.365 |
| 2.26.0 `5e5ec21d` | 20,002 | 3,095 | 5,015 | 2,963 | 210,50 | 416 → 419 | 454/2.365 |

Bộ đếm trong cửa sổ 500 tick ghi 0/251 kỳ bị giới hạn CPU cho bản 2.25.0 và 0/250 cho JAR bàn giao. TPS giữ khoảng 20 và cả hai đặt được ba bước trong cửa sổ đo. MSPT trung bình tăng 0,086 ms và P95 giảm 0,229 ms. Đây là mức đo trong một lượt trên mỗi bản, với một công trường và một thợ.

Cùng một thợ giữ 20 máu xuyên suốt cả hai lượt. Bản 2.25.0 tiếp tục đặt khối sau 138 tick kể từ khi đoạn giàn bị phá. JAR bàn giao tiếp tục sau 142 tick. Đến mốc 6.200 tick, bản cũ đặt thêm 15 khối và JAR bàn giao đặt thêm 38 khối thật. Vật liệu dành riêng giảm đúng số khối tương ứng. Tháp vẫn đang thi công khi dừng.

Lượt thăm dò 2.25.0 có tiến trình Gradle chạy trong lúc khởi động và 148/561 kỳ bị giới hạn CPU khi tính cả lượt. Bảng dùng lượt 2.25.0 chạy lại riêng với bộ đếm đặt đúng trong cửa sổ đo. Bản tích hợp thử thứ năm dùng SHA-256 bắt đầu bằng `60854fc4` đo 20,000 TPS và 2,663 MSPT trong lượt thăm dò. Dữ liệu chính ở trên lấy từ đúng hai JAR phát hành.
