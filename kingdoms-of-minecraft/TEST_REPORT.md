# Báo cáo kiểm thử

## Fabric 2.29.0 cho Minecraft Java 26.3

JAR 2.28.0 chấp nhận vị trí có hang lớn dưới nền trong ca đối chứng. Bản mới khảo sát các ô công trình ngầm, khối sát công trình và các lớp dưới nền. Phép thử xác nhận một khe nhỏ đủ nền đỡ vẫn hợp lệ. [GameTest đối chứng trên 2.28.0](docs/test-reports/2.29.0/baseline-2.28-underground-gametest.xml)

**4/4 ca khảo sát và thi công tập trung đạt** trên Fabric Dedicated Server với đúng JAR bàn giao. Máy chủ từ chối hang lớn, hồ nước ngầm, dung nham, nền mỏng và sỏi dễ sập trước khi trừ vật liệu, thức ăn hay phân công thợ. Ca dùng yêu cầu xác nhận thực tế từ Que Chỉ Huy thêm dung nham sau một bản xem trước hợp lệ. Vật liệu, thức ăn, phân công và vị trí người chơi chọn được giữ nguyên trong lúc kiểm tra và sau khi từ chối. [GameTest khảo sát](docs/test-reports/2.29.0/underground-gametest.xml) · [GameTest xác nhận bằng Que Chỉ Huy](docs/test-reports/2.29.0/command-stick-confirmation-gametest.xml)

Ca đang đào ghi nhận thợ thực hiện việc dọn đá trước khi xuất hiện dung nham. Khi hệ thống phát hiện nguy hiểm, công trình chuyển sang tạm dừng và giữ vật liệu còn lại. Cùng thợ đi bộ ra nền khô với đầy máu. Dung nham và tiến độ tại lúc dừng vẫn giữ nguyên. Ca xây xưởng trên mặt đất phía trên một khoang sâu cũng hoàn thành đúng từng khối. [Kết quả thi công thực tế](docs/test-reports/2.29.0/underground-gametest.xml)

Minecraft Client dùng đúng JAR bàn giao mở một thế giới chơi đơn đã có và kết nối Dedicated Server Fabric 26.3. Phiên chơi đơn tiếng Anh và phiên máy chủ riêng tiếng Việt đều ghi đúng ba dòng chat một lần khi vào. Ảnh xác nhận tên màu vàng, `v2.29.0` màu xanh dương và thông báo thành công màu xanh lá. Các tiến trình đều thoát với mã 0. [Chơi đơn tiếng Anh](docs/test-reports/2.29.0/chat-singleplayer-en.png) · [Dedicated Server tiếng Việt](docs/test-reports/2.29.0/chat-dedicated-vi.png)

**4/4 ca hồi quy địa hình 2.28.0 đạt** trong lượt riêng trên JAR bàn giao. Thợ qua hồ, thi công song song ngoài biển và qua vực, xây chìm và xuống cầu thang có nền đỡ. [Kết quả hồi quy địa hình](docs/test-reports/2.29.0/surface-terrain-gametest.xml)

**37/39 ca GameTest xây dựng đạt** trong lượt mở rộng. Các ca đạt gồm cấu hình cũ và ngưỡng tự chỉnh, giữ khe hang nhỏ khi đào, leo ra khỏi hố trong mỏ, cùng tầng hầm kéo xuống dưới giới hạn Y của lãnh thổ. Hai ca dài từng hết hạn trên 2.28.0 vẫn chưa hoàn thành. Mỏ sâu dừng ở 206/831 bước với lỗi tiếp cận, tháp canh ở 461/2.365 bước với trạng thái chờ thợ. [Kết quả mở rộng 2.29.0](docs/test-reports/2.29.0/packaged-construction-gametest.xml) · [Kết quả 2.28.0](docs/test-reports/2.28.0/packaged-construction-gametest.xml)

## Fabric 2.28.0 cho Minecraft Java 26.3

Trên đúng JAR 2.27.0, phép khảo sát xưởng ngập nước đếm 486 ô phải đào trong khi khu vực chỉ có một khối rắn cản trở. Xử lý sau đó có thể đào một ô nước rồi gặp nước chảy lại trước lúc đặt. Bản cập nhật dùng chung quy tắc khảo sát và thi công, giữ nước tự nhiên trong ô mở và ghi nhận vật liệu đã sử dụng khi đặt khối thật. [GameTest đối chứng](docs/test-reports/2.28.0/baseline-2.27-submerged-gametest.xml)

Lối tiếp cận cũ cần có nền vững ở phía bên kia khoảng trống. Tuyến mới nối từng đoạn từ chỗ đang đứng và cho thợ bước lên nền đã xây. Trong lượt thử tích hợp dưới nước, thợ còn đến đúng tầm ô đang chờ nhưng hàng đợi đã cuộn khỏi vị trí đó. Máy chủ nay giữ bước được chọn khi thợ lặn tới, kiểm tra tầm đặt toàn bộ các phần của bước rồi mới chuyển mục tiêu.

Bản thử đầu kích hoạt cứu hộ hố sâu ở tick 70 khi thợ đi xuống cầu thang còn nguyên. Trước đó, mặt bậc đỡ được thợ nhưng không thỏa điều kiện mặt khối nguyên. Bộ theo dõi nay nhận điểm tựa từ va chạm thực tế và lưu bậc hoặc nền nơi thợ đặt chân. Giàn hay trụ cứu hộ tạm không được ghi làm đích để leo về sau khi chúng bị dỡ. [Ca tái hiện đi cầu thang](docs/test-reports/2.28.0/stair-water-draft-baseline-gametest.xml)

**4/4 ca thi công có thanh toán đạt** trên Fabric Dedicated Server độc lập với đúng JAR bàn giao. Thợ đi qua hồ rồi xây xong xưởng. Hai thợ cùng thi công hai xưởng riêng ngoài biển và qua vực có cao độ khác nhau. Cả hai đạt 134/134 bước, thu hết giàn tạm và trả nước nguồn. Xưởng chìm đạt 135/135 bước, gồm một khối rắn phải đào, giữ nước ở các ô mở và thu hồi đúng một phiến gỗ. Một thợ khác xuống cầu thang thật, chạm ít nhất ba bậc rồi hoàn thành xưởng bên dưới. Các ca đối chiếu từng khối với bản thiết kế và xác nhận vật liệu chỉ dùng một lượt. [Kết quả thi công địa hình](docs/test-reports/2.28.0/paid-terrain-gametest.xml)

Fabric Client dùng đúng JAR bàn giao vào được thế giới Sinh tồn trên Dedicated Server 26.3 với Fabric Loader 0.20.1 và Fabric API 0.167.0+26.3. Cả hai tiến trình thoát với mã 0 sau khi máy chủ lưu thế giới. Lượt máy khách xác nhận khả năng vào thế giới và hiển thị Que Chỉ Huy với tiếng Việt. [Ảnh Client trong thế giới](docs/test-reports/2.28.0/client-survival.png)

Hai ca GameTest cứu hộ nước đạt trên cùng JAR. Thợ bơi lại bờ sau cú rơi và giữ nguyên UUID. Trong ca thứ hai, thợ đến được hai ô cần đặt từ một vị trí làm việc rồi ngoi lên lấy hơi, không mất máu và không dịch chuyển tức thời. [Kết quả cứu hộ nước](docs/test-reports/2.28.0/water-recovery-gametest.xml)

Ca thoát hố chạy riêng đạt. Cùng một thợ leo thang, giữ UUID, tiến độ và vật liệu đã thanh toán khi dỡ rồi nạp lại chunk, sau đó hoàn thành xưởng với đầy máu. Thợ thu dỡ thang tạm và đáy hố vẫn trống. [Kết quả thoát hố và nạp lại chunk](docs/test-reports/2.28.0/pit-reload-gametest.xml)

**32/34 ca GameTest xây dựng đạt** trong lượt mở rộng trên JAR bàn giao. Ca đào mỏ gặp hang bỏ qua cả ô đã rỗng trước khi tính chi phí lẫn ô mở ra sau khi nhận việc, chỉ thu một viên đá cuội từ ô thực sự đào. Bộ thử cũng đạt các ca thợ mỏ leo lại sau cú rơi, thợ đổi đường khi cột giàn bị hỏng và đặt khối khi có 50 sinh vật. [Kết quả mở rộng](docs/test-reports/2.28.0/packaged-construction-gametest.xml)

Hai kịch bản dài đã từng hết hạn trên 2.27.0 vẫn chưa hoàn thành trong lượt mở rộng. Ca đào toàn bộ mỏ trong đá đặc đạt 475/831 bước và báo chờ thợ ở tick 28.002. Ca xây toàn bộ tháp canh còn đang thi công ở bước 567/2.365 tại tick 36.002. [Đối chiếu 2.27.0](docs/test-reports/2.27.0/packaged-gametest.xml)

## Fabric 2.27.0 cho Minecraft Java 26.3

Bản 2.26.0 ghi vận tốc leo ở cuối tick máy chủ. Ở tick sau, Navigation, Brain và MoveControl có thể thay chuyển động trước khi Minecraft xử lý va chạm và trọng lực. Thợ cũng có thể chọn lối vào ở một cột giàn xa dù đang đứng trên sàn giàn có thể nối tiếp. Bản cập nhật giữ một bộ điều khiển cho mỗi chặng leo, kiểm tra khối đỡ thực tế ngay khi di chuyển và ưu tiên nối lối từ sàn hiện tại. [Ca đối chứng vượt khe trên 2.26.0](docs/test-reports/2.27.0/baseline-gap.xml)

**7/7 ca GameTest địa hình đạt trên JAR bàn giao.** Thợ dựng cầu tạm qua khe và xây đủ 134/134 bước. Ca hố và dỡ tải giữ UUID, tiến độ, vật liệu và thang rồi hoàn thành công trình. Khi có thợ rảnh, người đó đặt các khối công trình trong lúc thợ chính leo, với một người thi công và một khoản vật liệu dành riêng. GameTest cũng kiểm tra hầm có ô đã thông, thợ mỏ tiếp tục khai thác, dựng điểm tựa khi thiếu vách, sửa thang gãy trước lệnh AI cạnh tranh và dùng chung cột giàn. [Kết quả bảy ca](docs/test-reports/2.27.0/terrain-gametest.xml)

Ca hố sâu 36 block xác nhận thợ tự dựng đủ 36 bậc thang và 36 khối tựa, lên nền cứng với đầy máu rồi dọn 72 khối tạm sau khi tuyến dùng chung được nhả. Trong ca vận hành mỏ đã hoàn thành, thợ mỏ rơi khỏi tuyến, leo lại và tiếp tục khai thác, vận chuyển quặng vào kho. [Kết quả hố sâu](docs/test-reports/2.27.0/deep-rescue-gametest.xml) · [Kết quả kiểm thử mở rộng](docs/test-reports/2.27.0/packaged-gametest.xml)

Máy chủ Fabric độc lập kiểm tra bản lưu đang leo, tháo một bậc thang trong lượt mở lại và theo dõi các bước thi công sau khi thợ thoát hố. Client chạy chính JAR bàn giao đến màn hình chính tiếng Việt và thoát bình thường. Lượt Client dừng tại màn hình chính và chưa đo FPS trong thế giới. [Nhật ký kiểm thử máy chủ](docs/test-reports/2.27.0/native-construction.md) · [Ảnh màn hình chính Client](docs/test-reports/2.27.0/client-title.png)

**26/29 ca GameTest mở rộng đạt.** Các ca đạt gồm thi công khi có 50 sinh vật, leo giàn tới mái lâu đài và lối đi trên tường, cùng hai thợ hoàn thành hai công trình riêng. Ba ca hết thời hạn gồm tìm lối qua cột giàn thay thế sau khi cột đầu bị phá, xây toàn bộ mỏ trong đá đặc (607/831 bước) và xây toàn bộ tháp canh (425/2.365 bước). [Kết quả mở rộng](docs/test-reports/2.27.0/packaged-gametest.xml)

Hai lượt riêng của ca đổi cột giàn cho kết quả khác nhau trên cùng JAR. Một lượt hết 3.502 tick sau khi thợ đã đặt bốn đốt ở cột mới. Lượt có ghi dấu vết đi hết cột mới, đạt tầm thi công và giữ đủ máu. [Lượt hết thời hạn](docs/test-reports/2.27.0/replacement-shaft-timeout.xml) · [Lượt có ghi dấu vết](docs/test-reports/2.27.0/replacement-shaft-traced.xml)

Trong cửa sổ đo 500 tick với cùng một thợ và cùng bản lưu tháp, cả 2.26.0 và 2.27.0 giữ khoảng 20 TPS. MSPT trung bình tăng từ 2,314 lên 3,034 ms. Phép thử trên một công trường chưa đại diện cho tải ở nhiều vương quốc. [Số liệu máy chủ](docs/test-reports/2.27.0/native-construction.md#đo-tps-mspt-và-tiến-độ-trên-cùng-bản-lưu)

## Fabric 2.26.0 cho Minecraft Java 26.3

Trên JAR 2.25.0, thợ vẫn bám cột giàn cũ ở Y 20,25 khi hết 3.502 tick sau kịch bản phá một đoạn giàn giữa lượt leo. Một ca khác cho thấy tọa độ giàn đã lưu ở chunk chưa tải chặn việc dỡ một cụm độc lập ở chunk đang hoạt động. [Đối chiếu giàn bị phá](docs/test-reports/2.26.0/baseline-broken-scaffold.xml) · [Đối chiếu dỡ giàn](docs/test-reports/2.26.0/baseline-cleanup.xml)

`BlueprintConstruction` giữ lượt giàn qua các lần chạy hàng đợi và phân công một thợ cho mỗi công trình. `BuilderScaffoldAccess` giới hạn thời gian tiếp cận, dựng và leo, kiểm tra các đoạn đã đặt và ưu tiên giữ đường đang có tiến triển. `BuilderScaffoldCleanup` giữ các cụm còn người phụ thuộc vào giàn và thử lại lối xuống khi lối cũ bị cản. `BlueprintMenu` bỏ điều chỉnh số thợ từng công trình, còn giới hạn nghề phía máy chủ xử lý tại `Wanderers` qua dữ liệu `NpcRoster`.

Trước đây một tuyến giàn có thể gửi cùng điểm leo cho cả hai thợ và chỉ hủy lệnh của thợ dẫn đầu khi bỏ tuyến. Bộ lập lịch cũng có thể thay tuyến đang dùng khi cửa sổ chọn khối dịch chuyển. Bản mới ghi thợ, vị trí làm việc và các ô giữ chỗ cùng một lượt giàn. Một lượt hết hạn sau 100 tick không tiến triển, còn một lối vào có tối đa ba lần tìm đường. Sau khi đoạn giàn hỏng hoặc lượt hết hạn, máy chủ nhả lệnh di chuyển, tạm hoãn thử lại vị trí tương ứng và giữ phần thi công đã hoàn tất. Việc chờ bảo vệ người đang đứng trên giàn được xử lý riêng.

Các lượt thử dài phát hiện cú rơi khi đổi từ giàn treo sang lệnh đi bộ và cú rơi khi thợ chạy quá gờ hạ hẹp. JAR bàn giao dùng lối xuống giàn đã kiểm tra, trừ khi thợ có thể bước ngay sang nền chắc bên cạnh. Đường có đoạn hạ từ hai block trở lên cần nền đỡ đủ rộng. Khi mở lại đúng bản lưu đã tái hiện hai cú rơi, thợ giữ 20 máu, giữ phân công và đưa tháp từ 509 lên 539/2.365 bước trong 3.200 tick.

Trong lượt mở bản lưu cũ từng phân công hai thợ, máy chủ giao một thợ cho tháp và dùng thợ còn lại cho xưởng riêng. Sau khi bị phá một đoạn giàn, thợ tháp đặt được khối tiếp theo sau 36 tick. Sau 6.200 tick, xưởng đạt 117/134 bước và tháp đạt 446/2.365 bước. Cả hai thợ giữ đủ 20 máu. [Đối chiếu theo tick trên Dedicated Server](docs/test-reports/2.26.0/native-construction.md)

**34/36 GameTest xây dựng và phân công đạt trên JAR bàn giao.** Các ca đạt gồm dựng giàn thay thế khi giàn bị phá, xuống giàn trước khi tháo, giữ giàn có người sử dụng, hoàn thành xưởng có 50 sinh vật và hoàn thành hai công trình riêng khi một thợ phải dỡ tải giữa chừng. Các ca giới hạn nghề xác nhận máy chủ chặn thợ thứ ba và giữ cư dân gốc khi nâng cấp dữ liệu. Năm ca xưởng vượt thời hạn ở bản thử trước đều đạt sau khi phép chọn chỗ đứng trên giàn dùng đúng điều kiện tầm với của thao tác đặt bản thiết kế. Thao tác phá khối và đặt giàn vẫn kiểm tra đường nhìn. [Kết quả chi tiết](docs/test-reports/2.26.0/packaged-gametest.xml)

Hai ca chưa đạt là hoàn thành toàn bộ mỏ sâu (533/831 bước) và toàn bộ tháp canh (499/2.365 bước) trước hạn GameTest. Bộ kiểm thử rộng hơn trên một bản tích hợp trước đó đạt 169/174. Ba ca của lượt rộng chạm giới hạn 64 vương quốc khi lập dữ liệu thử, hai ca còn lại là mỏ và tháp. [Kết quả lượt tích hợp trước](docs/test-reports/2.26.0/integration-preflight.xml)

Trong hai lượt đo 500 tick trên cùng bản lưu một thợ, TPS giữ khoảng 20 trên cả hai bản. MSPT trung bình tăng từ 3,009 lên 3,095 và P95 giảm từ 5,244 xuống 5,015 ms. Hai bản đều đặt thêm ba khối trong cửa sổ đo. Ở mốc 6.200 tick, 2.25.0 đạt 431/2.365 bước và JAR bàn giao đạt 454/2.365 bước. Thợ giữ đủ 20 máu ở cả hai lượt. [Số liệu gốc và cách đo](docs/test-reports/2.26.0/native-construction.md)

## Fabric 2.25.0 cho Minecraft Java 26.3

Trên 2.24.0, hai UUID thợ biến mất khỏi danh sách phân công sau 340 tick dỡ tải giữa chừng. Ca này dùng công trình đã thanh toán qua hệ thống xây dựng thực tế. [Kết quả đối chiếu 2.24.0](docs/test-reports/2.25.0/baseline-builder-gametest.xml)

Trên Fabric Dedicated Server với JAR bàn giao, xưởng giữ đúng thợ, 133/138 bước và phần vật liệu còn lại sau khi mở lại thế giới và chờ 520 tick với chunk của thợ chưa tải. Khi chunk được tải, cùng thợ tự quay lại, hoàn thành 138/138 bước, đặt đúng loại khối ở 134/134 vị trí và dỡ hết 12 khối giàn tạm. Kho chung giữ nguyên trong lượt thử. [Diễn biến theo tick](docs/test-reports/2.25.0/dedicated-recovery.md)

Hai ca dỡ giàn chạy riêng đều đạt trên JAR bàn giao. Thợ xuống đất trước khi giàn bị tháo. Người khác còn đứng trên giàn tiếp tục được bảo vệ, và giàn do người chơi đặt vẫn tồn tại. [Kết quả GameTest](docs/test-reports/2.25.0/scaffold-safety-gametest.xml)

Trong ca riêng có 50 con heo và 32 ô bị chiếm bởi thực thể, 2.24.0 đứng ở 0/134 bước tại tick 11.000. Bản bàn giao giữ cả hai thợ, thi công ở các ô còn trống rồi quay lại đặt đủ 134/134 bước sau khi dời vật cản. Lượt riêng vẫn chờ hoàn tất dỡ giàn khi hết thời hạn. Ba ca phân công còn lại đều đạt, gồm giữ đủ hai UUID qua 340 tick dỡ tải. [Đối chiếu 2.24.0](docs/test-reports/2.25.0/baseline-crowd-gametest.xml) · [Kiểm thử JAR bàn giao](docs/test-reports/2.25.0/builder-gametest.xml)

Lượt tháp canh dài mở bản sao thế giới từ 416/2.365 bước. JAR bàn giao đạt 435 sau 4.200 tick và 443 sau tổng cộng 22.700 tick, có thi công trở lại sau bình minh. Bản 2.24.0 đạt 418 bước ở mốc 4.200 tick. Lượt dài xác nhận tiến độ, UUID, khối đã đặt và vật liệu đã trả tiền. Tháp vẫn đang thi công lúc dừng và đôi lúc thợ phải thử lại lối tiếp cận. [Lượt thử Dedicated Server](docs/test-reports/2.25.0/dedicated-recovery.md)

**166/171 GameTest đạt** khi chạy cùng JAR bàn giao trên máy chủ Fabric độc lập. Các ca về giữ nhiệm vụ dân làng, đi tiếp khi đường được mở và gỡ mục xây dựng khỏi thao tác với thợ đều đạt. [Kết quả đầy đủ](docs/test-reports/2.25.0/packaged-gametest.xml)

| Ca chưa đạt trong bộ thử đầy đủ | Kết quả cuối |
| --- | --- |
| Toàn bộ mỏ sâu | Dừng ở 541/831 bước. Một lượt chẩn đoán riêng trên bản thử trước bản bàn giao còn tái hiện một ô trần ngoài tầm thao tác từ sàn mỏ. |
| Xưởng có 50 sinh vật | Dừng ở 128/134 bước và báo thiếu lối tiếp cận. Lượt riêng đạt 134/134 bước và còn bốn khối giàn tạm. |
| Toàn bộ tháp canh | Dừng ở 700/2.365 bước và báo thiếu lối tiếp cận. |
| Giàn giáo trên mái nhà có sân hiên | Ca thử hết thời hạn sau khi ghi nhận một khối giàn. |
| Xác nhận chỉ điều động thợ rảnh | Thế giới dùng chung chạm giới hạn 64 vương quốc khi tạo vương quốc cho ca thử. |

Hai ca về mái sân hiên và xác nhận huy động thợ đều đạt khi chạy lại riêng trên đúng JAR bàn giao. [Mái sân hiên](docs/test-reports/2.25.0/focused-terrace-gametest.xml) · [Huy động thợ](docs/test-reports/2.25.0/focused-mobilization-gametest.xml)

Phép đo tải tuần tự với 50, 100 và 200 sinh vật giữ khoảng 20 TPS trên cả hai bản. MSPT lần lượt đổi từ 3,729 xuống 3,604, từ 5,102 xuống 4,951 và từ 8,193 xuống 8,108. Lượt gọi tìm đường giảm từ 19 xuống 10, từ 229 xuống 200 và từ 192 xuống 175. Sau 400 tick, tiến độ giữ 16 bước ở ca 50 và giảm từ 28 xuống 25, từ 24 xuống 19 ở hai ca đông hơn. Báo cáo ghi cả thời gian AI và bộ nhớ. Các cửa sổ đo chưa đủ để đánh giá rò rỉ bộ nhớ qua nhiều giờ hoặc độ mượt trên máy khách đồ họa. [Số liệu và phương pháp](docs/test-reports/2.25.0/crowd-performance.md)

## Fabric 2.24.0 cho Minecraft Java 26.3

Fabric Client và Dedicated Server trong chế độ Sinh tồn ghi nhận thợ cầm kéo, cúp, xẻng, rìu và đúng khối bản thiết kế khi đặt. Các cú vung khớp tick thay đổi khối. Khoảng cách lớn nhất ghi được từ mắt đến tâm khối là 3,00 block. Người chơi đứng gần vẫn quan sát được thợ giữ hướng nhìn vào mục tiêu. [Phiên Minecraft và ảnh](docs/test-reports/2.24.0/native-construction.md)

JAR bàn giao mở lại xưởng đang dở ở bước 133/138 với 12 khối giàn giáo đã lưu. Thợ leo xuống, đặt nốt nội thất và đèn, dỡ toàn bộ giàn giáo tạm rồi hoàn thành 138/138 bước. Đối chiếu đúng loại khối ở 134/134 vị trí. Kiểm tra sau khi hoàn thành đếm được 0 khối giàn giáo tạm và 0 vật phẩm giàn giáo rơi ra. [Phiên Minecraft và ảnh](docs/test-reports/2.24.0/native-construction.md)

**163/166 GameTest đạt** trên Fabric Dedicated Server độc lập với đúng JAR bàn giao. Các ca đạt gồm tiếp cận vị trí cao lấy từ bản thiết kế lâu đài, tường thành và nhà nhiều tầng, phá giàn giáo mà không rơi vật phẩm, bảo toàn giàn giáo Vanilla và chờ thực thể khác rời giàn trước khi dỡ. [Kết quả GameTest](docs/test-reports/2.24.0/packaged-gametest.xml)

Ba ca tiếp cận vị trí cao của lâu đài, tường thành và nhà nhiều tầng cũng đạt khi chạy riêng trên cùng JAR. [Kết quả lượt chạy riêng](docs/test-reports/2.24.0/high-work-gametest.xml)

| Ca chưa đạt trong bộ thử đầy đủ | Kết quả cuối |
|---|---|
| Xưởng sau khi mở lối đi cho thợ | Tiếp tục đến 129/135 bước và báo thiếu lối tiếp cận. |
| Mỏ sâu 20 block | Dọn đủ 541 khối và tiến đến 709/831 bước. Tại hạn thử, công trình ở trạng thái chờ thợ. |
| Toàn bộ tháp canh | Tiến đến 1.713/2.365 bước bằng các lối đi và giàn giáo thực tế. Tại hạn thử, công trình ở trạng thái chờ thợ. |

Lượt Sinh tồn riêng đã dựng giàn, leo qua sàn cao và tiến tới 416/2.365 bước của tháp canh. JAR bàn giao mở lại đúng tiến độ và giữ hai khối giàn đã lưu. Lượt chạy thêm 7.000 tick dừng ở cùng mốc với trạng thái chờ thợ. [Chi tiết ca tháp canh](docs/test-reports/2.24.0/native-construction.md)

## Fabric 2.23.0 cho Minecraft Java 26.3

**157/157 GameTest đạt** trên Fabric Dedicated Server độc lập, dùng đúng JAR phát hành. [Kết quả GameTest](docs/test-reports/2.23.0/packaged-gametest.xml)

- Xác nhận với 0, 1 và 2 thợ, khi cả nhóm bận, khi thợ chưa thể làm và khi kho thiếu bữa đầu ca. Giao dịch lỗi giữ nguyên kho. Thợ đã huy động được giữ cho công trình sau khi nạp lại dữ liệu.
- Hai thợ ở xa cùng làm, tạm dừng và hoàn thành từ tiến độ cũ. Một ca khác chặn lối của thợ, kiểm tra nguyên nhân tạm dừng, mở lối và hoàn thành từ vật liệu đã thu.
- Thử dọn vật cản, đặt khối đúng bản thiết kế, trả vật phẩm thu hồi về kho, hoàn thành và đi qua cầu thang mỏ sâu 20 block. Ca hoạt ảnh kiểm tra nhịp lấy đà và thời điểm chạm khi đặt khối.

Minecraft Client tiếng Việt và Fabric Dedicated Server chạy đúng JAR 2.23.0. Trong Sinh tồn, người chơi dùng Que Chỉ Huy để chọn, thanh toán và xây xưởng làm cung tên. Thợ ở cách 42 block tự đến công trường, tiếp tục từ bước 32/137 sau khi khởi động lại và hoàn thành 137/137 bước. Đối chiếu đúng loại khối tại 134/134 vị trí, thu hồi ba khúc gỗ và giữ nguyên khối kính ngoài công trường. Hai lần xác nhận khi thiếu thợ hoặc thợ bận đều giữ nguyên kho. [Phiên Minecraft và ảnh](docs/test-reports/2.23.0/native-construction.md)

Ca nhà mái phẳng ghi nhận hai thợ đặt khối trong cùng một tick. Khi họ thiếu lối tiếp cận trên mặt bằng thử nâng cao, dự án hiển thị lý do tạm dừng. Sau khi bổ sung lối ngoài phạm vi bản thiết kế, hai thợ tự tiếp tục cùng dự án và hoàn thành 2.601/2.601 bước bằng vật liệu đã thanh toán. Đối chiếu đúng loại khối tại 2.614/2.614 vị trí, gồm cả 483 vị trí dưới mặt đất. Một phần ca thử dùng tick tăng tốc. Phiên này chưa đo FPS hoặc TPS. [Phiên Minecraft và ảnh](docs/test-reports/2.23.0/native-construction.md)

## Fabric 2.22.0 cho Minecraft Java 26.3

**154/154 GameTest đạt** trên Fabric Dedicated Server độc lập, dùng đúng JAR phát hành. [Kết quả GameTest](docs/test-reports/2.22.0/packaged-gametest.xml)

- Cùng một ca thử, JAR 2.21.0 chờ thợ xây với tiến độ 0. Bản 2.22.0 phân công cả hai thợ xây ở xa, tiếp tục sau tạm dừng và hoàn thành công trình. Kiểm tra thêm việc thu hồi vật cản, dữ liệu tiến độ và vật phẩm dành riêng.
- Kho nhận 100 ván từ ba loại theo tỷ lệ 40/30/30. Ca thử kiểm tra phiến, cầu thang, tấm kính và màu giường, từ chối khoản thiếu mà không đổi kho, rồi hoàn lại đúng các biến thể chưa dùng.
- Kiểm thử trình chọn bản thiết kế tính đúng tổng nhóm, báo thiếu một phiến và giữ lại vật phẩm thuộc nhóm khác khi thanh toán.

Minecraft Client tiếng Việt và Fabric Dedicated Server chạy trọn quy trình chọn xưởng làm cung tên, thanh toán bằng các biến thể và thi công. Hai thợ xây bắt đầu cách 45–49 block, dọn ba khúc gỗ và hoàn thành 137 bước. Đối chiếu đủ 134 vị trí với loại khối gốc của bản thiết kế. [Phiên Minecraft và ảnh](docs/test-reports/2.22.0/native-construction.md)

## Fabric 2.21.0 cho Minecraft Java 26.3

**152/152 GameTest đạt** trên Fabric Dedicated Server độc lập, dùng đúng JAR phát hành. [Kết quả GameTest](docs/test-reports/2.21.0/packaged-gametest.xml)

- Chọn vị trí từ một phía, đổi phía đứng rồi xác nhận. Hướng lưu theo lượt chọn ban đầu và menu bỏ thao tác xoay. Tháp canh, tháp góc và lâu đài xác sống được đối chiếu với lối vào trong dữ liệu bản thiết kế.
- Thợ xây tiếp tục khi bản thiết kế gặp thùng đồ, đất xuất hiện sau xác nhận hoặc tầng hầm có đá. Kiểm tra khối đúng thiết kế và khối ngoài phạm vi, vật phẩm có tên riêng về kho, kho đầy trì hoãn phá khối và kho đủ chỗ cho phép thi công tiếp. Mỏ sâu 20 block có cầu thang đi được và trả đá cuội về kho.
- Ca hoạt ảnh xác nhận nhịp vung tiếp tục đến thời điểm phá khối, chuyển sang nhịp đặt khối và trở về tư thế nghỉ. Ca thu nguyên liệu xác nhận vật liệu dành riêng chỉ được dùng một lần.

Minecraft Client tiếng Việt kiểm tra bản xem trước quay về phía người chơi và giữ hướng 180° khi người chơi đổi phía. Thợ xây hoàn thành 137 bước, thu hồi ba khúc gỗ, giữ khối đúng thiết kế và khối kính ngoài phạm vi. Báo cáo có ảnh búa trong tay và nhật ký nhịp vung khi thi công. [Phiên Minecraft và ảnh](docs/test-reports/2.21.0/native-construction.md)

## Fabric 2.20.0 cho Minecraft Java 26.3

**150/150 GameTest đạt** trên Fabric Dedicated Server độc lập, dùng đúng JAR phát hành. [Kết quả GameTest](docs/test-reports/2.20.0/packaged-gametest.xml)

- Thử xác nhận khi kho thiếu, khi một người cấp Đồng đặt bản thiết kế vượt cả ranh giới ngang lẫn chiều sâu, khi có vật cản và khi hủy đơn đã trả nguyên liệu. Ca kiểm thử dùng vật liệu dành riêng để thi công nhiều đợt, lưu tiến độ và số dư cùng kho, rồi kiểm tra hoàn vật liệu chưa dùng đúng một lần.
- Kho đủ sức chứa toàn bộ nguyên liệu cho mẫu lâu đài trang trí. Kiểm tra lại số lượng ở các trang cuối sau khi lưu và nạp. Bản sao thế giới 2.19.1 giữ mục kho tại ô 213 và nhập đủ bốn công trình vào dữ liệu mới. [Báo cáo nâng cấp](MIGRATION_REPORT.md)
- Kiểm thử dân làng đi tuyến dài qua thời điểm hết hạn cũ, nối tiếp khi Minecraft chỉ tìm được một đoạn đường và lính hộ tống giữ đường khi đang ở trên không. Các lỗi cũ được tái hiện riêng trên 2.19.1. Kiểm tra thêm Warden chuyển điểm tuần tra và giữ mục tiêu trong lúc đi vòng qua vật cản.
- Đo trước và sau trong trận 80 lính và 80 Zombie. Lượt Dedicated hỗn hợp có thêm 12 dân làng và 4 Warden. Cả hai kịch bản giữ gần 20 TPS. Phiên đồ họa có MSPT trung bình cao hơn và FPS trung vị thấp hơn. Đợt dỡ và tải lại khu vực ba lần giữ đầy đủ 176 UUID. [Báo cáo hiệu năng](PERFORMANCE_REPORT.md) · [Số đo và phương pháp](docs/test-reports/2.20.0/native-combat.md)

Minecraft Client chạy tiếng Việt hiển thị đầy đủ 14 nguyên liệu của xưởng làm cung tên qua hai trang. Số lượng và màu của đá cuội đổi ngay khi kho được bổ sung trong lúc menu đang mở. Thử hủy, xác nhận khi thiếu một mũi tên, rồi thêm đúng món còn thiếu và đặt công trình xoay 90° ngoài lãnh thổ. [Phiên Minecraft và ảnh giao diện](docs/test-reports/2.20.0/native-blueprint.md)

## Fabric 2.19.1 cho Minecraft Java 26.3

**144/144 GameTest đạt** trên Fabric Dedicated Server độc lập, dùng đúng JAR phát hành. [Kết quả GameTest](docs/test-reports/2.19.1/packaged-gametest.xml)

- Gói tương tác Minecraft với tay chính trống tháo đúng một liên kết trong nhóm mười NPC. Người giữ nhận lại dây có tên riêng ngay cả khi tay chính là ô trống duy nhất. Ca kiểm thử cũng gửi lại tương tác, dùng tay phụ khi đang cầm Que Chỉ Huy và thử tháo dây của người khác. Bộ thử giữ được liên kết dây cũ qua NBT của 2.19.0 và kiểm tra NPC đi vòng qua vật cản.
- Dân làng đứng ngoài trời trong lãnh thổ có thể gia nhập ngay từ Que Chỉ Huy, kể cả khi người chơi đứng ngay ngoài ranh giới. Ca thành công thu đúng 10 Emerald từ nhiều ô, giữ nguyên UUID, trao huy hiệu Đồng và để giường, nghề ở trạng thái chưa được chỉ định. Máy chủ từ chối chi thiếu, vượt sức chứa, dùng NPC đã gia nhập, gửi lại giao dịch hoặc tiếp tục khi NPC đã bước ra ngoài biên.

Trong Minecraft Client kết nối Dedicated Server với cùng JAR, người chơi buộc hai dây có tên, tháo một dây bằng tay chính trống và giữ liên kết còn lại qua lần mở lại máy chủ. Các lượt chiêu mộ đã xác nhận ở khoảng cách 2 và 2,75 block. Mỗi lượt thành công giảm từ 14 xuống 4 Emerald và giữ UUID của dân làng ngoài trời. Báo cáo ghi lại cả những lượt bị máy chủ từ chối và túi đồ sau mỗi thao tác. [Phiên Minecraft và ảnh giao diện](docs/test-reports/2.19.1/native-interactions.md)

## Fabric 2.19.0 cho Minecraft Java 26.3

**143/143 GameTest đạt** trên Fabric Dedicated Server độc lập, dùng đúng JAR phát hành. [Kết quả GameTest](docs/test-reports/2.19.0/packaged-gametest.xml)

- Dân làng theo Dây Xích từ Village thử nghiệm tới doanh trại. Que Chỉ Huy gán đúng giường riêng, thu 10 Emerald từ nhiều ô túi đồ và trả dây một lần. Máy chủ từ chối giường cụt, giường đã có chủ và yêu cầu gửi lại. Dân làng giữ UUID, nhận huy hiệu Đồng, ngủ đúng giường và ngừng dùng giường đã phá.
- Nâng vương quốc bằng điểm EXP, gồm khoản trừ đi qua mốc cấp người chơi, từ chối chi thiếu, giới hạn cấp 30 và đọc lại cấp vương quốc đã lưu. Kho chung thử gửi, rút, chuyển qua trang, quyền quản lý, đồ có dữ liệu riêng, giới hạn sức chứa và giao nguyên liệu nguyên tử cho NPC.
- Lượt mỏ dùng hai thợ xây, 541 lượt đào và 290 nhóm đặt block. Khi thiếu thức ăn, công trình chờ tiếp tế. Cầu thang sâu 20 block đi được cả hai chiều. Thợ mỏ dùng cúp và thức ăn, chuyển sản phẩm về kho rồi trở lại đúng giường vào đêm. Mẫu sắt xuất hiện ở cấp 6. Mẫu chịu thử bằng Creative, piston và TNT, còn quặng Vanilla tuân theo quy tắc Minecraft.
- Các ca nghề kiểm tra chỉ nhận nghề một lần, giới hạn hai thợ xây, yêu cầu công trình, nghề cũ, hoạt ảnh và công cụ hiển thị. Ca sản xuất dùng cây giống, nông sản, nhiên liệu, đồ ăn và công cụ có thật. Ca thợ săn dùng mũi tên kho và chuyển loot của đúng con mồi về kho một lần.
- Lính nhận và trả trang bị qua gói tương tác Minecraft. Bốn nhiệm vụ kiểm tra vị trí chốt, lối đi trên tường, tuần tra và trở lại bảo vệ sau giao chiến. Đòn đánh cùng vương quốc bị chặn. Các ca chiếm đóng tiếp tục kiểm tra chuyển quyền và kho cùng việc loại bỏ thao tác ngoại giao.

Phiên Client và Dedicated Server độc lập kiểm tra bảng cấp, mở kho qua Que Chỉ Huy và chuyển đúng vật phẩm có tên, Efficiency IV và độ mòn sang kho rồi trở lại túi. [Phiên đồ họa và ảnh](docs/test-reports/2.19.0/native-economy.md) · [Báo cáo hiệu năng](PERFORMANCE_REPORT.md)

## Fabric 2.18.0 cho Minecraft Java 26.3

**135/135 GameTest đạt** trên Fabric Dedicated Server độc lập với Loader 0.20.0 và đúng JAR phát hành. Các ca san nền kiểm tra hai thứ tự cao độ, xóa cây, vách đá, công trình mới đặt, rương có đồ, nước và dung nham. Ca hang kiểm tra Grass Block tại Y đã lấy, bốn lớp Dirt khi cần, không đổi lớp sâu hơn và giữ khối cạnh ranh giới. Menu hiển thị tiến độ khi đang san rồi mở khóa đúng thao tác xác nhận. [Kết quả GameTest](docs/test-reports/2.18.0/packaged-gametest.xml)

Ca hồi quy kích hoạt dòng nước bằng tick Minecraft sau khi cột liền kề đã san. Bản thử trước khi sửa có nước chảy trở lại cột đó. JAR cuối giữ cột đã san khô tới khi hoàn thành, giữ nguồn nước bên ngoài và cho nước chảy bình thường sau đó. Bộ thử cũng kiểm tra quyền và chồng lấn, khôi phục vị trí đang san từ SavedData, giữ lệnh đã hoàn thành và đọc dữ liệu theo định dạng 2.17.0.

Trong Minecraft Java 26.3, người chơi chọn hai góc bằng Que Chỉ Huy trên bản sao Overworld seed 42 ở chế độ Sinh tồn. Vùng 96 × 64 cắt qua sườn dốc, rừng và vũng nước tự nhiên. Kết quả có đúng 6.144 Grass Block ở Y64 và toàn bộ khoảng phía trên là không khí. Cả bốn mốc ngoài biên và các mẫu hang tự nhiên sâu bên dưới giữ nguyên. Sau khi khởi động lại Dedicated Server, menu còn đủ hai góc và một nút xác nhận. Người chơi xác nhận thành công, máy chủ lưu đúng lãnh thổ và giữ lại khối đã đặt sau khi san. [Phiên thử Minecraft và ảnh giao diện](docs/test-reports/2.18.0/native-founding.md)

Vùng thứ hai có sông tự nhiên và góc đầu ở Y74, góc sau ở Y68. Cả 1.024 cột đều có Grass Block ở Y74 và không khí phía trên. Điểm đối chứng trên sông có bốn lớp Dirt từ Y70 đến Y73 và nước gốc ở Y62 vẫn còn. [Đối chiếu thế giới đã lưu](docs/test-reports/2.18.0/native-founding-evidence.txt)

Máy chủ giới hạn mỗi lượt xử lý ở 12 cột, 192 lượt đọc trạng thái khối và 72 lượt ghi. Bản đồ độ cao của chunk giúp bỏ qua phần không khí phía trên. Khi gặp chunk chưa tải, quy trình tạm dừng và tự tiếp tục từ cột đó khi chunk được tải.

## Fabric 2.17.0 cho Minecraft Java 26.3

**133/133 GameTest đạt** trên Dedicated Server Fabric độc lập dùng đúng JAR phát hành. Vua nhận sát thương khi cận vệ còn sống và thời gian miễn sát thương mặc định vẫn hoạt động. Ca khác xác nhận Warden giữ mức máu khi tải lại, rồi có thể bị hạ. Mũi tên đã rời cung vẫn gây sát thương khi lính không còn lệnh hiện tại. Ca liên minh xác nhận đòn đánh đồng minh vẫn bị chặn. [Kết quả GameTest](docs/test-reports/2.17.0/packaged-gametest.xml)

Người ngoài đã mở rương và đặt, phá khối, đèn, nội thất và giường hai phần trong lãnh thổ. Cổng còn nguyên vẫn chắn lối đi bằng va chạm. Ca máy chủ xác nhận công dân, lính và Warden nhận sát thương của đối phương. Thử nghiệm qua kết nối Fabric xác nhận một tiếng dân làng cho dân thường, một gói âm kim loại cho mỗi ca lính hoàng gia và lính đã huấn luyện, cùng một gói âm khi 80 lính trong cùng khu vực nhận đủ 80 lượt sát thương ở một tick.

Một phiên Minecraft Client kết nối Dedicated Server đã đi qua tám pha giao chiến ngày và đêm tại hai vương quốc NPC. Cả hai phe ghi nhận sát thương thực qua AI. Vua, cận vệ, dân làng và Warden đều mất máu ở các đòn thử, kể cả sau khi các thực thể dỡ rồi tải lại với cùng UUID. Kết nối người chơi được giữ xuyên suốt. [Nhật ký giao chiến](docs/test-reports/2.17.0/native-combat.md)

So sánh 46 rương tự sinh ở hai bản sao của cùng thế giới seed 42 dùng đúng vị trí, mã bảng và seed loot. Tất cả 46 rương của 2.17.0 cho nội dung khác nhau. Mẫu tăng từ 5 lên 71 kim cương quy đổi, từ 7 lên 59 ngọc lục bảo quy đổi, và từ 0 lên 31 chồng trang bị hoặc sách phù phép. GameTest bổ sung ca thiết lập tỷ lệ, số lượng, tổ hợp enchant hợp lệ, bảo toàn rương đã mở và rương của công trình người chơi. [Đối chiếu nội dung đã lưu](docs/test-reports/2.17.0/natural-loot-comparison.txt)

## Fabric 2.16.0 cho Minecraft Java 26.3

**125/125 GameTest đạt** trên Dedicated Server Fabric độc lập dùng đúng JAR phát hành. Đã kiểm tra san nền sau điểm thứ hai, cắt và lấp tại Y của điểm đầu, giới hạn chồng lấn, lưu tiến độ, quyền xây dựng và bảo toàn công trình. Phiên Minecraft Client xác nhận vùng 120 block được chuẩn bị trước khi người chơi bấm xác nhận. Menu mở lại giữ hai tọa độ và chỉ hiện nút xác nhận cho vùng hợp lệ. [GameTest độc lập](docs/test-reports/2.16.0/packaged-gametest.xml) · [Phiên thử Que Chỉ Huy](docs/test-reports/2.16.0/native-founding.md)

Vua chặn sát thương của đối phương khi còn cận vệ được phân công, kể cả lúc cận vệ đang ở chunk chưa tải. Đòn kết liễu sau khi hạ cận vệ cuối chuyển quyền ngay trong hòa bình. Hai ca xác nhận chuyển cho chính người chơi hạ vua và cho vương quốc quản lý lính hạ vua. Dữ liệu thử kiểm tra UUID thửa đất, rương hiện hữu, kho tài nguyên, giới hạn sức chứa và xử lý lần chuyển trùng.

Đã dùng sát thương và rương thật để kiểm tra đột kích khi cánh cổng còn nguyên. Cổng nâng hạ từng hàng và vẫn đóng khi đêm đến hoặc có báo động. Trên bản sao thế giới 2.12.0, hai cổng nâng và hai cổng phụ đổi trạng thái thật qua nửa đêm, trưa và đêm. Cả bốn giữ UUID, vị trí, lính gác và chế độ. Bản sao được ghi theo định dạng không có HP. [Nhật ký nâng cấp bốn cổng](docs/test-reports/2.16.0/legacy-gates.txt)

Warden dùng 1.782 mặt của hình học gốc. Đã kiểm tra trực quan Warden với JAR phát hành trong Minecraft Client 26.3. Bộ thử Dedicated tiếp tục kiểm tra kích thước, ba kỹ năng và quy trình sửa chữa. Bản 2.15.0 cũng hiện đủ mô hình trong cấu hình OpenGL thử nghiệm, nên chưa tái hiện được triệu chứng chấm nhỏ. [Phiên đồ họa và ảnh đối chiếu](docs/test-reports/2.16.0/native-warden.md)

## Fabric 2.15.0 cho Minecraft Java 26.3

**122/122 GameTest đạt** trên Dedicated Server Fabric độc lập với đúng JAR phát hành. Hai ca hộ tống giao lệnh qua Que Chỉ Huy, ưu tiên mob đe dọa người được bảo vệ, xác nhận sát thương thực, không đánh đồng minh, quay lại đội hình, bỏ mục tiêu nằm ngoài giới hạn và lưu hủy lệnh một lính trong đội. [Kết quả GameTest](docs/test-reports/2.15.0/packaged-gametest.xml)

Ca trang bị dùng thao tác ném từ người chơi, kiểm tra quyền, mặc đúng ô, hai lính không cùng nhận một món, món cũ rơi đúng một lần và dữ liệu vật phẩm còn sau khi tải lại thực thể. Ca chiến đấu xác nhận cung và nỏ bắn đạn thật. Kiếm giữ hiệu ứng khi lính chuyển về cận chiến. Ca tuyển mộ xác nhận tân binh của người chơi không nhận vũ khí hay giáp miễn phí.

Ca nghề nghiệp xác nhận đào quặng rồi phát động tác, chặt và trồng lại bằng cây non có thật, câu tại mặt nước rồi thu cá vào túi NPC. Các ca có thao tác thực giữ ô trang bị rỗng cho công cụ hiển thị. Kiểm tra gói phát hành xác nhận có 25 texture nghề dân sự riêng và 13 bản dịch với cùng 810 khóa. Ca săn bằng cung và hoạt ảnh đồ họa của từng nghề riêng lẻ chưa có lượt kiểm thử trực tiếp.

Minecraft Client kết nối localhost với Dedicated Server độc lập và dùng đúng JAR phát hành. Đã ném đồ bằng phím Q, xác nhận lính mặc đúng ô, trả mũ cũ và giữ đủ trang bị khi mở lại cùng bản lưu sau khi khởi động lại máy chủ. Đã giao lệnh hộ tống để lính chủ động hạ Vindicator rồi quay lại đi theo, đổi thợ xây sang thợ mỏ, chỉ định quặng và quan sát động tác vung cúp khi NPC đào. Client và Dedicated Server đều thoát mã 0. [Nhật ký kiểm thử trực tiếp và ảnh](docs/test-reports/2.15.0/native-escort-equipment.md)

Báo cáo hiệu năng ghi phép đo cùng trận 80 lính và 80 zombie trước và sau cập nhật. [Báo cáo hiệu năng](PERFORMANCE_REPORT.md#fabric-2150-so-với-2140)

## Fabric 2.14.0 cho Minecraft Java 26.3

**116/116 GameTest đạt** trên Dedicated Server Fabric độc lập với đúng JAR phát hành. Ca Warden kiểm tra tải lại bằng NBT với cùng UUID và lượng máu, hình va chạm và tầm mắt, trạng thái chỉ bật với quyền sở hữu thực, tên hiển thị, Địa Chấn, Xung Phong, Hộ Vệ, ngăn sát thương đồng minh và thợ rèn tiêu thụ sắt thật khi sửa. Ca tử vong kiểm tra Warden giữ đủ 64 tick cho hoạt ảnh và Iron Golem Vanilla dùng thời gian cũ. [Kết quả GameTest](docs/test-reports/2.14.0/packaged-gametest.xml)

Ca Dây Xích kiểm tra công thức ba xích Vanilla theo cột dọc, xếp chồng 64, giữ dữ liệu trên vật phẩm và dây đang buộc khi chuyển từ bản cũ, thao tác buộc và tháo qua gói tương tác Minecraft, quyền điều khiển, mười liên kết độc lập, hoàn dây đúng một lần, giữ liên kết qua tải lại thực thể và kết nối lại, dân làng đi vòng vật cản và golem thuộc vương quốc đi theo.

Kiểm thử Minecraft Client và Dedicated Server trên bản sao thế giới 2.13.0 đã ghi nhận đúng golem cũ với mô hình Warden, UUID cũ, 300 máu tối đa và 20 giáp. Đã chế tạo Dây Xích trong Sinh tồn, mở lại cùng thế giới với hai dây đang nối, rồi tháo từng dây. Mỗi lần tháo trả về đúng một dây. Xích còn buộc được hiển thị riêng cho từng dân làng. [Warden trong Minecraft](docs/test-reports/2.14.0/native-warden.png) · [Công thức Dây Xích](docs/test-reports/2.14.0/native-chain-rope-recipe.png) · [Hai dây sau khởi động lại](docs/test-reports/2.14.0/native-two-ropes.png)

Mô hình dùng nguyên texture PNG đã nhúng và sáu hoạt ảnh Blockbench. Công cụ xuất dữ liệu kiểm tra từng mặt, UV và 12.180 keyframe. Hai đòn cận chiến và động tác kỹ năng dùng toàn bộ chuỗi khung hình với thời lượng phát phù hợp nhịp đánh cũ. Phản ứng khi trúng đòn do máy khách bổ sung. Hai ảnh Minecraft Client ở cùng tọa độ cho thấy hai tư thế đứng khác nhau. Các ca máy chủ xác nhận kỹ năng và thời lượng tử vong. Lượt đồ họa chưa ghi đủ chuyển động đi bộ, chiến đấu và tử vong. Bản này chưa đo FPS hoặc TPS trước và sau cập nhật. [Nhật ký phiên Minecraft Client và Dedicated](docs/test-reports/2.14.0/native-warden-rope.md)

## Fabric 2.13.0 cho Minecraft Java 26.3

**113/113 GameTest đạt** trên Dedicated Server Fabric 0.20.0 độc lập, dùng đúng JAR phát hành. Bộ thử kiểm tra lưu hai góc qua dữ liệu người chơi, xử lý vùng vừa bị chiếm trước lúc xác nhận và mở thẳng trang quản lý. Giao dịch tuyển dân làng thử thiếu tiền, thiếu quyền, yêu cầu giả mạo, gửi lại yêu cầu, thu từ nhiều ô và giữ nguyên UUID cùng tuổi của cư dân. [Kết quả GameTest](docs/test-reports/2.13.0/packaged-gametest.xml)

Phép thử chọn nghề kiểm tra cả 33 mục. Thợ mỏ khai thác quặng được phân công và nộp sắt vào kho. Thủ thư nhận đúng bục đọc sách. Lính nỏ chuyển nghề vẫn có vai trò chiến đấu và không phát sinh vật phẩm giáp hoặc vũ khí trong ô trang bị sau 140 tick. Phép thử Xây dựng đối chiếu 42 mã mẫu, bảy bảng vật liệu, bốn góc xoay, quyền xác nhận và dự án đã đăng ký với đúng tọa độ. Các ca thi công thực tế tiếp tục kiểm tra thợ xây đi đến công trường và tiêu thụ đúng nguyên liệu kho.

Minecraft Client trên Dedicated Server độc lập dùng cùng JAR. Đã mở lại vùng đã chọn, xác nhận thành lập, chiêu mộ một nông dân Vanilla với đúng 10 Emerald và đổi nghề để xem đồng phục thợ xây và bộ binh. Đã mở thẳng thư viện Xây dựng, đặt và xoay sân thợ làm cung, rồi xác nhận để lưu đúng một dự án. Máy khách và máy chủ đều thoát mã 0. Client kiểm thử hình ảnh dùng tiếng Anh. Đã đối chiếu khóa giao diện và tham số của cả 13 bản dịch. [Báo cáo trải nghiệm trực tiếp và ảnh](docs/test-reports/2.13.0/native-management.md)

Các trang tuyển mộ và chọn nghề lấy dữ liệu của cư dân được tương tác. Máy khách dựng ảnh thu nhỏ theo thẻ đang hiển thị, giữ tối đa 64 ảnh rồi giải phóng bộ nhớ đệm khi ngắt kết nối. Lượt này tập trung vào thao tác giao diện và chưa đo FPS hoặc TPS.

Lượt thử lại hai thành từ bản lưu xác nhận cả 14 cư dân từng đứng cạnh chân giường nay ngủ ở đúng giường cũ. Hai thành đạt 42/42 giường đang dùng ở mốc lấy mẫu, rồi thức dậy hết khi trời sáng. [Đối chiếu sau khi khởi động lại](docs/test-reports/2.13.0/PAIRED_BED_RESTART.md)

## Fabric 2.12.0 cho Minecraft Java 26.3

**107/107 GameTest đạt** trên Fabric Dedicated Server độc lập với đúng JAR phát hành. Các ca mới kiểm tra dân làng không nhiệm vụ đứng tại chỗ chờ, di chuyển theo điểm làm việc và ngủ trên giường thật, ưu tiên người dẫn và lệnh tuần tra được lưu. Các ca cổng kiểm tra marker tự sinh, khe bắc qua ranh giới chunk, cỏ thấp, trạng thái tấn công và bản ghi cổng đã vỡ. [Kết quả GameTest](docs/test-reports/2.12.0/packaged-gametest.xml)

GameTest Xích Sắt kiểm tra mười liên kết riêng, giới hạn quyền, hoàn trả một vật phẩm, sự kiện tử vong, đọc lại NBT cùng UUID khi người chơi kết nối lần nữa và đường vòng thực tế quanh tường. Máy khách đồ họa và Dedicated Server chạy đúng JAR phát hành. Lượt chơi Sinh tồn xác nhận xích hiển thị, giữ NPC cùng UUID qua lần tắt và mở máy chủ, rồi biến mất và trả đúng vật phẩm khi giữ Shift để tháo. [Đang nối](docs/test-reports/2.12.0/iron-chain-linked.png) · [Đã tháo](docs/test-reports/2.12.0/iron-chain-detached.png) · [Nhật ký](docs/test-reports/2.12.0/native-chain.txt)

Đã mở và lưu lại bản sao một vương quốc của 2.10.0 với bản tích hợp của 2.12.0 có cùng mã sinh cấu trúc. Dữ liệu mảnh cũ giữ `Width=128`, tám mẫu block công trình trùng khớp và chunk tâm không có thêm một lần khởi tạo thành. [Đối chiếu thế giới cũ](docs/test-reports/2.12.0/legacy-world.txt)

Lượt Dedicated trên seed 42 kiểm tra độc lập cấu trúc làng Vanilla, hai thành 128 × 128 block, hai chu kỳ tự đóng mở cổng và lần khởi động lại ở nửa đêm. Hai cổng chính và hai cổng hàng rào dùng fixture đăng ký cổng phụ giữ trạng thái vật lý và 500 HP. Bản 2.12.0 ghi nhận 34/42 và 36/42 cư dân có giường đã nằm ở mốc đêm thứ hai. Các cư dân còn lại đã tới phòng ngủ, nhưng một số chỉ tiếp cận được chân giường. [Nhật ký thế giới và kiểm tra NBT](docs/test-reports/2.12.0/native-world-cycle.md)

## Fabric 2.11.1 cho Minecraft Java 26.3

**98/98 GameTest đạt** trên Fabric Dedicated Server độc lập với Fabric Loader 0.20.0 và đúng JAR phát hành. Máy chủ nạp dữ liệu vương quốc và thoát mã 0 sau khi lưu. [Kết quả GameTest](docs/test-reports/2.11.1/packaged-gametest.xml)

- Mua một dân thường và hai lính nỏ trên nền trống, với kho lương thực và sắt bằng 0. Dân thường có huy hiệu Đồng. Hai lính có huy hiệu Bạc, vũ khí và giáp, nhận được lệnh đi theo ngay. Phép thử chỉ có một ô trống từ chối lô hai người và giữ nguyên Emerald, dân số và hồ sơ NPC.
- Cửa sổ thanh toán trả lại Emerald khi hủy, trả đúng tiền thừa và chỉ thu phí một lần. Mời trực tiếp giữ UUID của NPC. Huấn luyện riêng một cư dân hiện có dùng giá Emerald hiện hành và giữ thời gian huấn luyện.
- Phân giường chấp nhận cả hai nửa giường, giữ giường cũ khi giường mới đã có người và đọc lại đúng quyền dùng giường từ bản lưu. Bộ thử cũng chạy lại các ca tự tìm giường và lịch sinh hoạt dân làng.

Đã kiểm tra cửa sổ thanh toán bằng thao tác container gốc trên máy chủ. Lượt này chưa chạy lại máy khách đồ họa.

## Fabric 2.11.0 cho Minecraft Java 26.3

**96/96 GameTest đạt** khi chạy JAR phát hành trên Fabric Dedicated Loader 0.20.0. Đã đối chiếu 1.176 kế hoạch vật liệu của 42 mẫu, bảy vùng và bốn hướng xoay bằng registry Minecraft. Các ca Blueprint xác nhận kiểm tra quyền ở tầng hầm, chồng lấn và chunk chưa tải, dùng đúng lượng vật liệu đã nộp, thợ xây trực tiếp làm việc, giữ tiến độ và hoàn phần nguyên liệu chưa dùng. Lượt đầu dùng bối cảnh chung ghi nhận một lỗi tải khu vực lâu đài và một ca thi công dừng khi lịch ban ngày bị đổi. Lượt đạt dùng môi trường ban ngày riêng cho hai ca thi công, với cùng JAR phát hành. [Kết quả GameTest](docs/test-reports/2.11.0/packaged-gametest.xml)

JAR phát hành dựng xong nhà mái phẳng Đồng bằng bằng tám thợ NPC. Phép thử độc lập hoàn tất 2.598 nhóm thi công và đọc lại đúng loại block ở 2.614 vị trí, cùng 113 thuộc tính đã mã hóa cho cửa, giường, cầu thang, rương và đèn. Cả ba rương rỗng, kể cả hai rương tầng hầm. [Kiểm thử nhà mái phẳng](docs/test-reports/2.11.0/terrace-construction.txt)

Một lượt thử độc lập khác dùng bốn thợ xây doanh trại Đồng bằng xoay 180° với 268 block. Lệnh **Quân đội → Doanh trại** chọn thủ đô khi dự án còn dở, rồi chọn lối vào doanh trại sau khi xây xong. Điểm tập hợp vẫn đúng sau khi đọc lại dự án. Máy chủ lưu với danh sách ticket tải chunk thường trực rỗng. Ca này kiểm tra điểm đến do lệnh phát ra. [Kiểm thử doanh trại](docs/test-reports/2.11.0/barracks-rally.txt)

Đã dùng Que Chỉ Huy trong Minecraft Client kết nối với Dedicated Server độc lập qua localhost. Nhân vật thử có quyền Ruby và hai dân làng thợ xây trong một khu đất được cấp quyền. Giao diện liệt kê bản thiết kế, kích thước, chiều sâu tầng hầm và chênh lệch giữa số vật phẩm cần với số đang có. Danh mục Đồng bằng xuất ra 42 mã bản thiết kế.

Đã chọn nhà mái phẳng từ thư viện và đặt bóng phối cảnh tại điểm nhắm. Bóng đỏ xuất hiện khi cần san nền mà chưa được duyệt. Sau khi cho phép san nền, bóng chuyển xanh và hiện hình khối có họa tiết của mái, ban công, cửa sổ và công trình. Bốn lần xoay 90° đưa mặt trước qua bốn hướng rồi về hướng cũ. Nhóm ảnh nhà sử dụng JAR tích hợp ban đầu `7b93640328110c4f2f6b8d1cd5b1d27140148b7b9bec970c489d707ab5f0b1f7`. [Bóng đỏ](docs/test-reports/2.11.0/house-invalid.webp) · [Bóng xanh](docs/test-reports/2.11.0/house-valid.webp) · [Bốn góc xoay](docs/test-reports/2.11.0/house-four-rotations.webp) · [Vật liệu nhà](docs/test-reports/2.11.0/house-materials.webp)

Đã đặt quầy thương nhân ở Đồng bằng qua cùng menu. Giao diện hiển thị đủ kích thước 9 × 9 × 6, một trạm làm việc, 158 bước và 17 loại vật phẩm. Quầy xem trước hiện đầy đủ mái che kẻ sọc, kệ, cột, đèn và nền trong Minecraft. Ảnh quầy dùng JAR kiểm thử `777a69582b65377e6bab6908bafe7ec57e993a894cbff756c9841f8957c5360f`. [Thẻ vật liệu](docs/test-reports/2.11.0/merchant-materials.webp) · [Quầy xem trước](docs/test-reports/2.11.0/merchant-valid.webp)

Đã khởi công, tạm dừng rồi nộp chính xác 164 vật phẩm thuộc 17 loại từ túi đồ qua Que Chỉ Huy. Túi đồ sau khi nộp chỉ còn Que Chỉ Huy. Khi mở lại cùng thế giới trên tiến trình Minecraft khác với JAR kiểm thử `b3eda9282aabd27ea05c02936e3b23744bba725454ca39f7e6a8c988135e05f2`, dự án giữ nguyên UUID, khu đất, hướng, vị trí và trạng thái tạm dừng ở 0/158. Nhấn tiếp tục để thợ xây hoàn thành đủ 158 bước. Sau khi lưu, 158/158 vị trí khớp loại block và kho dự án hết vật tư. Rương mới trống, không có bảng loot. Hai kệ chứa sáu vật phẩm trang trí đã nộp. [Dự án sau khi mở lại](docs/test-reports/2.11.0/merchant-restart.webp) · [Quầy xây xong](docs/test-reports/2.11.0/merchant-built.webp)

Đã gỡ một block len xanh khỏi mái quầy rồi chọn kiểm tra và sửa trong menu. Dự án dùng đúng một block len xanh từ túi đồ, phục hồi vị trí bị hỏng và giữ nguyên các vật phẩm trên kệ. Rương vẫn trống sau lần sửa. [Nhật ký Minecraft và đối chiếu](docs/test-reports/2.11.0/native-blueprint.txt)

Máy khách cũng kết nối thành công với Dedicated Server chạy đúng JAR phát hành `4d15384ed37898688cb216eabf94b21e38655ce65b7d9e723f83b1619f3ce732`. Đã mở lại dự án quầy ở trạng thái hoàn thành và xem một quầy khác ở vị trí hợp lệ trong cùng thế giới. Các thành phần hiển thị, giao thức xem trước và mẫu công trình khớp từng byte với JAR kiểm thử liền trước. [Dự án hoàn thành](docs/test-reports/2.11.0/release-completed.webp) · [Mô hình xanh trên JAR phát hành](docs/test-reports/2.11.0/release-green.webp) · [Nhật ký](docs/test-reports/2.11.0/native-blueprint.txt)

Phạm vi thi công từ đầu đến cuối bao gồm xưởng làm cung, quầy thương nhân, doanh trại nhỏ và nhà mái phẳng. Chưa dựng trọn các mẫu còn lại hoặc đo tải đồng thời nhiều lâu đài. Mẫu cổng cung cấp khung và lối đi, phần cánh cổng chuyển động lắp bằng bộ cổng sẵn có. Chỉ bật san nền trên khu đất có thể san vì Minecraft lưu cùng trạng thái block cho đất tự nhiên và đất người chơi đã đặt.

## Fabric 2.10.0 cho Minecraft Java 26.3

**88/88 GameTest đạt** trên Fabric Loader 0.20.0 với đúng JAR phát hành. Các ca mới kiểm tra quyền sử dụng giường riêng, lưu chỗ ở, trạng thái ngủ gốc của Minecraft, tìm chỗ trú và thức dậy khi có báo động. Bộ thử kiểm tra cả luồng chăn nuôi và chữa trị từ kho xưởng, va chạm chiến đấu và các lỗi hồi quy trước đó. [XML GameTest](docs/test-reports/2.10.0/packaged-gametest.xml)

Dedicated Server Loader 0.20.1 sinh thế giới seed 42 mới với đúng JAR phát hành. Minecraft Client Loader 0.20.0 dùng cùng JAR kết nối qua localhost để quan sát một vương quốc Đồng bằng 128 × 128 block. Máy chủ và máy khách chạy Java 25, lưu thế giới và thoát mã 0. [Nhật ký chạy độc lập](docs/test-reports/2.10.0/native-daily-schedule.txt)

Tại mốc giữa trưa, cả 24 dân làng có nghề ở cách trạm đã gán tối đa 8 block theo mặt phẳng ngang. Nông dân thu hoạch rồi gieo lại sáu trong tám ô lúa mì đã chín trong phép thử có random tick bằng 0. [Ruộng và nông dân](docs/test-reports/2.10.0/day-farm.png)

Ở đêm đầu, cả 42 cư dân có giường riêng ngủ đúng giường đã đăng ký. Dữ liệu chunk ghi 42 vị trí khác nhau và 42 giường ở trạng thái có người nằm. Ảnh Minecraft cho thấy tư thế nằm, hướng đầu giường và huy hiệu ở cả giường quay bắc lẫn giường quay nam. [Giường hướng bắc](docs/test-reports/2.10.0/sleep-north.png) · [Giường hướng nam](docs/test-reports/2.10.0/sleep-south.png)

Sáu dân làng chưa có giường đều thức. Năm người ở dưới mái tại lần lấy mẫu đêm đầu và cả sáu ở dưới mái tại lần lấy mẫu đêm sau. Thành có 80 hồ sơ lính và tám Iron Golem. Cả 76 lính có thực thể trong các chunk được đọc đều thức ở hai lần lấy mẫu ban đêm. [Chỗ trú](docs/test-reports/2.10.0/night-shelter.png) · [Lính canh ban đêm](docs/test-reports/2.10.0/night-guard.png)

Cả 42 cư dân thức dậy sau khi trời sáng. Trong mẫu 21 giây sau bình minh, 21 trong 24 dân làng có nghề đã tiến gần hơn ít nhất một block đến trạm của họ. Ở lượt đêm riêng, Zombie kích hoạt báo động và cả 41 cư dân đang ngủ đều thức dậy. Quyền bảo vệ của thành chặn sát thương trong thử nghiệm đó. [Vị trí và trạng thái theo từng mốc](docs/test-reports/2.10.0/native-daily-schedule.txt)

Khi mở lại thế giới thử bằng đúng JAR, cả 42 hồ sơ giường giữ nguyên UUID cư dân, UUID vương quốc, dimension, tọa độ cửa và tọa độ giường. Đối chiếu khớp toàn bộ 137 hồ sơ vai trò và vị trí nhiệm vụ cùng 37 bộ nhớ trạm nghề của Minecraft. [Kiểm tra sau khi khởi động lại](docs/test-reports/2.10.0/restart-2.10.0.txt)

Đã mở bản sao thế giới 2.9.0 bằng JAR mới. Lượt này giữ nguyên UUID vương quốc, 115 UUID cư dân và lính, ba nhà, chín rương và 30.294 trạng thái block trong vùng đối chiếu. [Kiểm tra thế giới cũ](docs/test-reports/2.10.0/legacy-2.9.0.txt)

Trong trận 80 lính đấu 80 Zombie có máy khách đồ họa, FPS trung vị giữ ở 11 và MSPT trung bình giảm từ 18,380 xuống 11,661 ms. Lượt Dedicated riêng giữ gần 20 TPS với MSPT trung bình từ 10,052 xuống 9,923 ms và P99 từ 28,399 lên 57,050 ms. Khi ba thành chạy đồng thời, TPS tăng từ 14,364 lên 18,327 và MSPT trung bình giảm từ 66,876 xuống 52,028 ms. Mỗi ca đo gồm một lượt trước và một lượt sau. [Báo cáo hiệu năng](PERFORMANCE_REPORT.md)

Các ảnh và đối chiếu vị trí bao phủ một thành Đồng bằng trong điều kiện thử. Đã kiểm tra tìm chỗ trú và tình trạng thiếu giường qua dữ liệu runtime và GameTest. Chưa chụp dòng cảnh báo thiếu giường trong menu Que Chỉ Huy của một tài khoản quản lý.

## Fabric 2.9.0 cho Minecraft Java 26.3

**85/85 GameTest đạt** với Fabric Loader 0.20.0 và đúng JAR phát hành. Bộ thử kiểm tra bố cục nhà, kiến trúc và trạm nghề, cung thủ giữ ngắm khi mục tiêu khuất trong thời gian ngắn hoặc chuyển góc khi có đồng minh chắn, lính điều động giữ mục tiêu hợp lệ, tuần tra trở lại sau giao tranh và các ca hồi quy sát thương đồng minh. [XML GameTest](docs/test-reports/2.9.0/packaged-gametest.xml)

Dedicated Server Loader 0.20.1 tạo thế giới seed 42 bằng JAR phát hành và báo `Done`. Máy khách đồ họa Loader 0.20.0 dùng cùng JAR, kết nối qua localhost và chụp thành Đồng bằng rộng 128 × 128 block ở tâm `(496, 77, -752)`. Hai tiến trình thoát mã 0. [Toàn cảnh thành](docs/test-reports/2.9.0/city-overview.webp) · [Nhật ký và dữ liệu chunk](docs/test-reports/2.9.0/native-houses-and-workshops.txt)

| Mẫu nhà | Tâm nền | Khoảng cách gần nhất từ khung nhà đến mép lãnh thổ | Đường tới trục chính | Ảnh trong Minecraft |
|---|---|---:|---:|---|
| Mái phẳng viền gỗ | `(533, 76, -718)` | 18 block | 37 block | [Mặt ngoài](docs/test-reports/2.9.0/terrace-exterior.webp) · [Lối vào](docs/test-reports/2.9.0/terrace-approach.webp) · [Tầng hầm](docs/test-reports/2.9.0/terrace-cellar.webp) |
| Gỗ mái chữ A | `(485, 76, -717)` | 20 block | 12 block | [Mặt ngoài](docs/test-reports/2.9.0/chalet-exterior.webp) · [Mặt sau](docs/test-reports/2.9.0/chalet-rear.webp) · [Tầng hầm](docs/test-reports/2.9.0/chalet-cellar.webp) |
| Khung gỗ mái đồng xanh | `(458, 76, -718)` | 18 block | 40 block | [Mặt ngoài](docs/test-reports/2.9.0/copper-exterior.webp) · [Lối vào](docs/test-reports/2.9.0/copper-approach.webp) · [Tầng hầm](docs/test-reports/2.9.0/copper-cellar.webp) |

Dữ liệu Minecraft sau khi lưu xác nhận ba khung nhà riêng biệt, các điểm kiểm tra ở mái, lan can ban công, cửa, nội thất và cầu thang. Sáu rương tầng hầm giữ hai loại bảng loot cùng sáu seed khác nhau. Các ô đi bộ được đo có ánh sáng block từ 7–11 ở hai tầng nổi, 9–14 ở tầng hầm và 9–12 ở khoảng trống trên bậc thang. Tuyến từ nhà phía tây vòng qua một cây tự sinh và vẫn đi trên mặt đường. [Kiểm tra block và ánh sáng](docs/test-reports/2.9.0/native-houses-and-workshops.txt)

Đã chụp 24 công trình nghề nghiệp trong Minecraft. Dữ liệu chunk có 24 trạm làm việc, 24 rương với bảng loot của từng nghề và 24 lưới độ cao công trình khác nhau. Đã kiểm tra trực tiếp chuông của nhà nguyện, kệ sách, bia tập bắn, ống khói lò giáp và than lộ thiên ở xưởng mỏ. [Nông nghiệp và thực phẩm](docs/test-reports/2.9.0/jobs-produce.webp) · [Thủ công và khai thác](docs/test-reports/2.9.0/jobs-craft.webp) · [Lò rèn và kho](docs/test-reports/2.9.0/jobs-metal.webp) · [Dịch vụ](docs/test-reports/2.9.0/jobs-services.webp)

Huy hiệu đồng hiện trên ngực cùng một dân làng trước và sau khi tải lại tài nguyên bằng `F3 + T`. Ở lượt này, dân làng được đặt trên đường phố để có cùng góc nhìn ở cả hai ảnh. [Trước khi tải lại](docs/test-reports/2.9.0/badge-before.webp) · [Sau khi tải lại](docs/test-reports/2.9.0/badge-after.webp)

Đã mở và lưu bản sao một thành 2.8.0 bằng đúng JAR 2.9.0. Ba vị trí nhà, phiên bản bố cục đã lưu và chín rương đều khớp. Lượt dùng random tick mặc định ghi nhận năm ô cỏ đổi thành đất, còn đối chiếu với random tick tắt khớp toàn bộ 30.294 trạng thái block đã đo. [Bản đối chiếu](docs/test-reports/2.9.0/legacy-2.8.0.txt)

Trong trận 80 lính đấu 80 Zombie, MSPT trung bình trên Dedicated Server giảm từ 13,860 xuống 10,063 ms. Ở lượt có máy khách kết xuất phần mềm, MSPT tăng từ 10,786 lên 13,760 ms và FPS trung vị giảm từ 12 xuống 11. Cả hai phép đo giữ xấp xỉ 20 TPS. Lượt riêng sinh 64 chunk giảm từ 6,364 xuống 5,973 giây. Mỗi phép đo có một lượt trước và một lượt sau. [Báo cáo hiệu năng](PERFORMANCE_REPORT.md)

Ảnh và kiểm tra chunk bao phủ một thành đồng bằng duy nhất. Worldgen tiếp tục dành chỗ cho công trình có sẵn khi trùng với một phần thành. Chưa kiểm thử tình huống này trên mọi hạt giống, cấu hình Minecraft khác nhau hay GPU rời.

## Fabric 2.8.0 cho Minecraft Java 26.3

**81/81 GameTest đạt** trên Fabric Loader 0.20.0 với đúng JAR phát hành. Các ca nhà dân kiểm tra hình khối riêng của cả ba mẫu, nội thất, đường đi của Villager qua cầu thang, khoảng cách giữa các lô, ánh sáng và hai bảng loot tầng hầm. Các ca hồi quy tiếp tục chạy trên cùng JAR. [XML GameTest](docs/test-reports/2.8.0/packaged-gametest.xml)

Dedicated Server Loader 0.20.1 tạo thế giới seed 42 mới bằng JAR 2.8.0. Máy khách Loader 0.20.0 dùng cùng JAR kết nối localhost và chụp cả ba mẫu trong thành Đồng bằng rộng 128 × 128 block ở tâm `(496, 77, −752)`. Lượt chụp mặt ngoài diễn ra giữa trưa. Lượt chụp nội thất diễn ra vào nửa đêm. Máy khách và máy chủ cùng thoát mã 0.

| Mẫu | Mặt ngoài | Tầng trệt | Tầng ngủ | Tầng hầm |
|---|---|---|---|---|
| Mái phẳng viền gỗ | [Ảnh](docs/test-reports/2.8.0/terrace-exterior.png) | [Ảnh](docs/test-reports/2.8.0/terrace-living.png) | [Ảnh](docs/test-reports/2.8.0/terrace-upstairs.png) | [Ảnh](docs/test-reports/2.8.0/terrace-cellar.png) |
| Nhà gỗ mái chữ A | [Ảnh](docs/test-reports/2.8.0/chalet-exterior.png) | [Ảnh](docs/test-reports/2.8.0/chalet-living.png) | [Ảnh](docs/test-reports/2.8.0/chalet-upstairs.png) | [Ảnh](docs/test-reports/2.8.0/chalet-cellar.png) |
| Khung gỗ mái đồng xanh | [Ảnh](docs/test-reports/2.8.0/copper-exterior.png) | [Ảnh](docs/test-reports/2.8.0/copper-living.png) | [Ảnh](docs/test-reports/2.8.0/copper-upstairs.png) | [Ảnh](docs/test-reports/2.8.0/copper-cellar.png) |

Đối chiếu dữ liệu thế giới sau khi lưu ghi nhận đúng ba rương nhà dân ở ba vị trí mới trong thành, với 14 giường mỗi nhà. Lượt sinh mới ghi nhận 0 rương nhà dân tại 16 vị trí của bố cục 2.7.0. Ánh sáng do block phát ra đạt 7–11 trên 6 sàn sinh hoạt và phòng ngủ, 9–14 trên 3 sàn tầng hầm và 9–12 ở khoảng trống phía trên các bậc thang. Phép đo đọc trường `BlockLight` trong dữ liệu chunk. [Nhật ký Minecraft và số đo](docs/test-reports/2.8.0/native-houses.txt)

Sáu rương tầng hầm có sáu seed riêng. Sau khi giải bảng loot và đặt 11 vật phẩm thử vào mỗi rương vật tư, cả ba rương giữ đúng danh sách đồ khi khởi động lại. Ba rương đồ quý chưa mở tiếp tục giữ seed đã lưu. Lượt nạp một bản sao thế giới 2.7.0 đối chiếu lại 16 rương và 15.840 trạng thái block nhà dân, với 0 sai khác. [Kiểm tra rương](docs/test-reports/2.8.0/native-houses.txt) · [Kiểm tra bản sao 2.7.0](docs/test-reports/2.8.0/legacy-housing.txt)

## Fabric 2.7.0 cho Minecraft Java 26.3

**76/76 GameTest đạt** với Fabric Loader 0.20.0. Bộ thử chạy bên cạnh JAR phát hành có SHA-256 `16d7ca85bf7afbfeea001123ed7984c32a3f89fb717e806377e328b1c6a57952`. Các ca kiểm tra cánh cổng nâng từng hàng, lịch ngày đêm, chờ khi có thực thể, 500 HP dùng chung, dựng lại cổng và quyền quản lý. Kiểm thử Que Chỉ Huy bao gồm phím thả, menu, hồi sinh và túi đồ đầy sau khi mở lại.

Bộ thử giao tranh dùng đòn cận chiến và đòn quét, cung thủ đổi vị trí khi đồng minh chắn đường, đạn và TNT sau khi người bắn rời máy chủ, thuốc ném và đám mây thuốc, cùng vụ nổ neo hồi sinh. Đường tuần tra và cửa gỗ sồi cũng được kiểm tra bằng điều hướng Minecraft. [XML GameTest](docs/test-reports/2.7.0/packaged-gametest.xml)

Máy khách Loader 0.20.0 và Dedicated Loader 0.20.1 nạp đúng JAR phát hành qua localhost. Hai bên mở lại thành đồng bằng 128 × 128 seed 42. Thành được tạo bằng bản tích hợp có 29 lớp sinh công trình khớp từng byte với bản phát hành. Cánh cổng nâng lúc giữa trưa, hạ từng hàng sau khi chuyển tới nửa đêm và nâng lại khi trở về giữa trưa. Phép đối chiếu block và dữ liệu lưu xác nhận cổng giữ UUID, 500 HP và chế độ tự động. [Hai tháp](docs/test-reports/2.7.0/gate-towers.png) · [Cổng ban ngày](docs/test-reports/2.7.0/gate-day.png) · [Cổng đang hạ](docs/test-reports/2.7.0/gate-descending.png) · [Cổng ban đêm](docs/test-reports/2.7.0/gate-night.png)

Trong cùng phiên, nhân vật ở Sinh tồn giữ đúng một Que Chỉ Huy sau Q, Ctrl+Q và hồi sinh khi `keep_inventory=false`. Kiểm tra dưới đất trong 32 block xác nhận khối đất đối chứng rơi và Que Chỉ Huy vẫn nằm trong túi. Máy chủ lưu thế giới và cả hai tiến trình thoát mã 0. [Nhật ký cổng và Que Chỉ Huy](docs/test-reports/2.7.0/native-gate-and-stick.txt)

Phép thử chuyển đổi riêng mở lại bản sao thành 2.6.0 hai lần, đối chiếu 500 HP và UUID của tám lính gác. Ca lưu khi cổng lớn đang nâng ở hàng 3 giữ UUID, tiếp tục đến hàng 7 và giữ 500 HP sau khi mở lại. Nhật ký kèm mã SHA của bản kiểm thử phần cổng. [Cổng cũ](docs/test-reports/2.7.0/legacy-gate.txt) · [Khởi động lại giữa chuyển động](docs/test-reports/2.7.0/large-gate-restart.txt)

Hai phép đo so sánh JAR phát hành 2.6.0 và 2.7.0 trong trận 80 bộ binh đấu 80 Zombie. Trên máy khách Linux kết xuất phần mềm, FPS trung vị là 11 ở cả hai bản, còn MSPT trung bình giảm từ 19,271 xuống 12,793 ms. Phép đo Dedicated riêng giữ khoảng 20 TPS, với MSPT trung bình từ 10,781 lên 10,856 ms và P95 tăng. [Phương pháp và số liệu](PERFORMANCE_REPORT.md) · [Trận có máy khách](docs/test-reports/2.7.0/graphics-battle.txt) · [Trận Dedicated](docs/test-reports/2.7.0/dedicated-battle.txt)

## Fabric 2.6.0 cho Minecraft Java 26.3

**63/63 GameTest đạt** trên Minecraft Java 26.3 bằng JAR phát hành có SHA-256 `417e698b4e7227509af4d3526e7b759a79b08c6304faf64242b93b2d33ccfe55`. Các ca kiểm tra thành 128 block, phiên bản lâu đài cũ, quái mang trang bị gốc, ba Zombie đánh vào HP chung của cổng từ các vị trí khác nhau, hỗ trợ vượt vật cản và đổi mục tiêu hợp lệ của lính. [XML GameTest](docs/test-reports/2.6.0/packaged-gametest.xml)

JAR phát hành sinh thành đồng bằng 128 × 128 block tại `(496,77,-752)` trên seed 42. Kiểm đếm có 48 dân thường, vua, 80 lính và tám golem 300 HP. Cả tám golem tìm được đường về lò rèn trong lượt thử. Đã đối chiếu 24 trạm nghề, 17 liên kết nghề Minecraft, 64 giường, bốn doanh trại và cổng nam 11 × 12 block với tám lính đứng bên trong. [Kiểm đếm thành mới](docs/test-reports/2.6.0/compact-census.txt)

Máy khách đồ họa Loader 0.20.0 kết nối Dedicated Server Loader 0.20.1 qua localhost và mở lại một thành đồng bằng cùng seed. Hai bên dùng JAR phát hành để ghi ảnh toàn thành và phòng ngai. Ảnh mặt tiền ghi trong lượt sinh thành bằng bản tích hợp `de05ceb8`. Hai JAR có các lớp sinh công trình khớp từng byte. Máy chủ lưu thế giới và cả hai tiến trình thoát mã 0. [Mặt tiền lâu đài](docs/test-reports/2.6.0/palace-front.png) · [Thành 128 block](docs/test-reports/2.6.0/compact-city.png) · [Phòng ngai](docs/test-reports/2.6.0/palace-throne.png) · [Nhật ký](docs/test-reports/2.6.0/compact-city-visual.txt)

Phép thử riêng trên JAR phát hành chạy bộ sinh quái gốc 2.400 lượt trong sa mạc lúc nửa đêm, với bộ lọc đếm Zombie thường. Có 46 lượt tạo 5 Zombie và 56 lượt tạo 6 Zombie. Đây là kích thước cụm sinh tại điểm thử. [Dữ liệu cụm Zombie](docs/test-reports/2.6.0/zombie-natural.txt)

Bản sao thành đầm lầy 256 × 256 block từ 2.5.1 khởi động và lưu bằng JAR phát hành. Bốn bản ghi cấu trúc giữ bề rộng 256 và phiên bản lâu đài 3. Mẫu đối chiếu giữ 49 UUID, 11 vị trí công trình và dữ liệu cổng phía nam. [Kiểm tra nâng cấp thành](docs/test-reports/2.6.0/legacy-city.txt) · [Báo cáo nâng cấp](MIGRATION_REPORT.md)

Hai JAR phát hành chạy lần lượt với 80 bộ binh và 80 Zombie cùng trang bị, mỗi lượt đo 400 tick. Cả hai giữ xấp xỉ 20 TPS. MSPT trung bình giảm từ 16,427 xuống 14,758 và P95 từ 29,482 xuống 24,175 ms. FPS trung vị giảm từ 11 xuống 7 trên máy khách Linux kết xuất phần mềm. [Phương pháp đo](PERFORMANCE_REPORT.md) · [Số liệu gốc](docs/test-reports/2.6.0/battle-performance.txt)

## Fabric 2.5.1 cho Minecraft Java 26.3

**56/56 GameTest đạt** trên Minecraft Java 26.3 bằng JAR có SHA-256 `65f09cac46a5155e49764620eb96c1e78042e1b12c59a7b78670879f9ba80b9f`. Bộ thử chạy riêng cạnh JAR phát hành. Ca tuần tra đối chiếu năm tuyến nội thành, UUID của 20 lính trên tường và 20 lính nội thành, các đoạn qua góc, tháp và cổng, xử lý vật cản và tiếp tục tuần tra sau giao tranh. Ca cung điện kiểm tra phiên bản mới và hình học của các phiên bản đã lưu. [XML GameTest](docs/test-reports/2.5.1/packaged-gametest.xml)

Máy khách Java 26.3 với Loader 0.20.0 kết nối máy chủ Dedicated Loader 0.20.1 qua localhost. Cả hai dùng đúng JAR phát hành và mở lại thành đầm lầy seed 42 do bản tích hợp tạo. Các lớp sinh công trình của hai bản khớp từng byte. Ảnh ghi lại mái vòm, đại sảnh, phòng ngai, phòng ngủ, phòng bản đồ và kho báu. Máy chủ lưu thế giới và cả hai tiến trình thoát mã 0. [Cung điện](docs/test-reports/2.5.1/palace-domes.png) · [Đại sảnh](docs/test-reports/2.5.1/palace-hall.png) · [Phòng ngai](docs/test-reports/2.5.1/palace-throne.png) · [Phòng ngủ](docs/test-reports/2.5.1/royal-bedroom.png) · [Phòng bản đồ](docs/test-reports/2.5.1/royal-map-room.png) · [Kho báu](docs/test-reports/2.5.1/royal-vault.png)

Trong cùng phiên, năm mẫu vị trí của một lính tường giữ nguyên Y 84 và có Z giảm từ 47,84 xuống −14,73 sau 12 giây, dọc tường phía tây. Máy chủ chỉ đọc tọa độ của lính. [Nhật ký máy chủ và máy khách](docs/test-reports/2.5.1/release-palace-and-patrol.txt)

Trong phép thử hình học riêng, bộ tìm đường Minecraft đi được cả 128 đoạn liền nhau của vòng tường 256 × 256 block, kể cả đoạn khép vòng. 1.004 ô đi bộ có nền đỡ và chỗ trống, với đường đi giữ nguyên độ cao trên tường. Ba ca thử cung điện riêng xác nhận nội thất, lối đi giữa các tầng và phiên bản kiến trúc cũ. [Vòng tường](docs/test-reports/2.5.1/full-wall-loop.xml) · [Cung điện](docs/test-reports/2.5.1/palace-focused.xml)

Trên bản sao thế giới 2.5.0, máy chủ dùng JAR bàn giao ghi vị trí của cùng một lính tường di chuyển theo trục X từ 440,63 đến 450,22 ở Y 90. Lính nội thành giữ nguyên UUID và đi theo tuyến mới. Bản lưu sau kiểm tra giữ 40 UUID lính, 133 hồ sơ thực thể, tám rương và các block lâu đài, cổng đã đối chiếu. [Kiểm tra nâng cấp](docs/test-reports/2.5.1/legacy-patrol-upgrade.txt)

Phép thử đồ họa dùng một máy khách trên Linux và máy chủ localhost. Phép đo đường đi tập trung vào seed 42, cùng bộ thử tự động kiểm tra tuyến và tình huống giao tranh.

## Fabric 2.5.0 cho Minecraft Java 26.3

**52/52 GameTest đạt** trên Minecraft Java 26.3 với Fabric Loader 0.20.0. Bộ kiểm thử chạy riêng bên cạnh đúng JAR phát hành. Các ca kiểm tra Zombie xuất hiện ban đêm, tử vong ngay tick đầu dưới nắng trực tiếp, đồn trú chờ đến đêm, cầu thang và kho báu lâu đài, chế tạo và đặt cổng, HP dùng chung, dựng lại cổng, quyền cướp kho, cùng việc kiểm tra lại rương đôi và xe mỏ có kho khi cổng được dựng lại. [XML GameTest](docs/test-reports/2.5.0/packaged-gametest.xml)

Máy khách Fabric Loader 0.20.0 và Dedicated Server Loader 0.20.1 nạp đúng JAR phát hành có SHA-256 `639e98b3df916ae32ac7c25685b6a4747af15a553e2cfa0d467c643454d407ac`. Máy chủ mở lại thế giới thử và lặp đủ ba bước kiểm tra Zombie giữa trưa, nửa đêm và trở lại giữa trưa.

Máy khách chọn tiếng Việt trong Minecraft và mở bàn chế tạo ở chế độ Sinh tồn. Sổ công thức đặt bốn thỏi sắt, ba song sắt và hai ván gỗ vào đúng ô. Ô kết quả hiển thị vật phẩm **Cổng Thành**. Người chơi lấy cổng vào thanh nhanh, và máy chủ xác nhận đúng một `kingdomsofmc:gate_kit` ở ô đầu. [Công thức tiếng Việt](docs/test-reports/2.5.0/vietnamese-gate-recipe.png) · [Vật phẩm đã nhận](docs/test-reports/2.5.0/vietnamese-crafted-gate.png) · [Nhật ký Minecraft](docs/test-reports/2.5.0/release-client-server.txt)

Bản dựng tích hợp `993e3367` sinh thành đầm lầy trong thế giới seed 42 mới. Máy khách Loader 0.20.0 kết nối máy chủ Dedicated Loader 0.20.1 qua localhost. Ảnh ghi lại lâu đài hai tầng nổi, đại sảnh, phòng ngai, rương tầng hầm và đèn ở cổng lúc nửa đêm. Máy chủ đã lưu thế giới. Cả hai tiến trình thoát mã 0. [Lâu đài](docs/test-reports/2.5.0/castle-exterior.png) · [Đại sảnh](docs/test-reports/2.5.0/castle-hall.png) · [Phòng ngai](docs/test-reports/2.5.0/castle-throne.png) · [Tầng hầm](docs/test-reports/2.5.0/castle-vault.png) · [Trong cổng](docs/test-reports/2.5.0/gate-interior-night.png) · [Ngoài cổng](docs/test-reports/2.5.0/gate-exterior-night.png)

Cũng trên bản dựng tích hợp, máy chủ từ chối triệu hồi Zombie lúc giữa trưa. Lệnh tương tự vào nửa đêm tạo Zombie mang dấu kiểm tra. Sau khi chuyển sang giữa trưa trong điều kiện trời quang, phép truy vấn ba giây sau xác nhận Zombie đó đã biến mất. Bệ kiểm tra nằm ngoài tường và tiếp xúc trực tiếp với bầu trời. [Nhật ký Minecraft](docs/test-reports/2.5.0/architecture-candidate.txt)

Phép thử riêng nạp đúng JAR bàn giao và cố định vị trí cầu thang trùng với nhịp đèn. Đạt 2/2 ca, gồm vị trí đèn cách đều, khoảng hở ở cầu thang và dân làng tự đi lên đỉnh tường. [XML kiểm thử tường và đèn](docs/test-reports/2.5.0/fortification-alignment.xml)

Máy chủ nâng cấp bản sao thành 2.4.0, lưu rồi mở lại với đúng JAR bàn giao. Các điểm đối chiếu của lâu đài cũ, rương, tài nguyên và UUID vẫn khớp. Cổng cũ đọc được 500/500 HP, và hai lính gác chuyển vào trong giữ nguyên UUID sau lần mở lại. [Báo cáo nâng cấp](MIGRATION_REPORT.md) · [Biên bản kiểm tra save](docs/test-reports/2.5.0/legacy-2.4-upgrade.md)

Phạm vi kiểm tra đồ họa là Minecraft Java 26.3 trên Linux, một máy khách qua localhost và một nhân vật thử. Các phép thử sinh thành dùng seed 42 và các bản sao thế giới. Windows, đăng nhập Microsoft qua Internet và máy chủ nhiều người chơi nằm ngoài phạm vi lượt này.

## Fabric 2.4.0 cho Minecraft Java 26.3

**44/44 GameTest đạt** trên trình khởi chạy Fabric độc lập với Loader 0.20.0. Bộ thử nạp riêng bên cạnh JAR phát hành có SHA-256 `f848259ba5cb3ae93d4a0751d6d0de64e3c522d320aa71922f7c2c037bf49b40`. Các ca về thành mới kiểm tra ghép khoảnh theo chunk, bố trí nghề và đội hình, cổng 11 × 12 block, đường tuần tra, dân làng tự đi từ đường lên đỉnh tường, nối các tầng lâu đài và sinh rương kho báu. [XML GameTest](docs/test-reports/2.4.0/packaged-gametest.xml)

Máy khách Loader 0.20.0 và Dedicated Server Loader 0.20.1 cùng nạp JAR phát hành. Máy chủ mở lại thế giới đã lưu và máy khách kết nối, trở về điểm quan sát bên ngoài cổng. Vòm vẫn hiện trên máy khách và máy chủ xác nhận đúng block đá ở khóa vòm. [Cổng sau khi mở lại](docs/test-reports/2.4.0/grand-gate-reconnect.png) · [Log kết nối lại](docs/test-reports/2.4.0/grand-gate-reconnect.txt)

Trong lượt sinh cổng mới với bản dựng `7dc110cb`, máy khách Loader 0.20.0 kết nối localhost đến Dedicated Server Loader 0.20.1. Cổng phía nam sinh trong một thế giới seed 42 mới. Máy khách hiển thị vòm đá, khóa vòm, cờ tím, hàng cổng đóng và đường bậc. Kiểm tra block trên server xác nhận khóa vòm, hướng cờ và sàn gỗ ở ngoài tường. Server lưu thế giới và cả hai tiến trình thoát mã 0. [Cổng chính trong thế giới mới](docs/test-reports/2.4.0/grand-gate-final.png) · [Log xác nhận](docs/test-reports/2.4.0/grand-gate-final.txt)

Bản dựng kiến trúc `49ec0fef` được dùng cho lượt tham quan bên dưới, trước khi bổ sung vòm cổng và siết quy tắc nhận trạm nghề. Máy khách Java 26.3 với Loader 0.20.0 kết nối Dedicated Server Loader 0.20.1 qua localhost. Thế giới mới ở seed 42 sinh thành đầm lầy tại `(-400,71,0)`. Máy chủ xác nhận hàng cổng gỗ đước đang đóng và sàn gỗ thật tại lối tiếp cận phía nam. Máy chủ lưu thế giới và cả hai tiến trình thoát mã 0. [Đường vào cổng trong bản dựng kiến trúc](docs/test-reports/2.4.0/south-approach.png) · [Log máy khách và máy chủ](docs/test-reports/2.4.0/graphical-dedicated.txt)

Các góc khác trong cùng thành ghi lại mái và sân lâu đài, ngai vàng, rương và đèn ở kho báu tầng hầm, cầu thang lên tường, tháp, nhà và ruộng trong phố. [Lâu đài](docs/test-reports/2.4.0/royal-keep.png) · [Phòng ngai](docs/test-reports/2.4.0/royal-throne-room.png) · [Kho báu tầng hầm](docs/test-reports/2.4.0/royal-vault.png) · [Tường và khu phố](docs/test-reports/2.4.0/wall-and-neighborhood.png)

Phép đo điểm sinh của Minecraft trên seed 42 xét cùng một vùng 5.984 × 5.984 block. Bộ sinh thành mới chấp nhận 24 vị trí, còn bộ sinh làng Vanilla chấp nhận 23 vị trí. Khi tắt thay làng, bộ thử tìm lại đúng 23 vị trí Vanilla. Đây là số vị trí vượt kiểm tra biome và địa hình trong một vùng của một seed. [Nhật ký phép đo](docs/test-reports/2.4.0/city-frequency.txt) · [XML GameTest mật độ](docs/test-reports/2.4.0/city-frequency.xml)

Thành đồng bằng seed 42 rộng đúng 256 × 256 block. JAR bàn giao mở lại đủ 48 dân thường, vua, 80 lính và 8 Iron Golem 300 HP. Đội hình gồm 20 lính tường, 8 lính cổng, 12 cận vệ, 20 lính tuần tra nội thành và 20 lính doanh trại. Đã đối chiếu 88 UUID quân đồn trú và golem, giáp phù phép Diamond hoặc Netherite ở bốn ô của từng lính và 17 dân làng có nghề Minecraft được gán đúng trạm. Ca hồi quy ba kỹ năng golem có trong bộ GameTest. [Dữ liệu đội hình và trạm nghề](docs/test-reports/2.4.0/native-population.txt) · [Vị trí tám chốt cổng đã lưu trong lượt sinh trước](docs/test-reports/2.4.0/physical-gate-census.txt)

Một golem từ chốt cổng tự đi về lò rèn và phục hồi từ 50 lên 75 HP sau 116 tick. Trong lượt đo hiệu năng, 7/8 golem tìm được đường tới lò, gồm các vị trí ở cổng, khu dân cư, phía tây lâu đài và khu quân sự. Chốt phía đông lâu đài chưa có đường đi trong mẫu. Lượt mở lại độc lập cùng JAR có 3/8 đường khả dụng tại các vị trí và thời điểm khác. [Kết quả đo và sửa golem](PERFORMANCE_REPORT.md) · [Mẫu mở lại](docs/test-reports/2.4.0/native-population.txt)

Kho báu hoàng gia mặc định có tám rương. Trên bản sao save, rương đã mở giữ đúng 17 đá cuội ở ô 26 sau khi mở lại với JAR bàn giao. Bảng loot đã dùng vẫn ở trạng thái đã mở. Đo ánh sáng block được 1 ở điểm thử trong kho và 7 ở điểm thử trong phòng ngai. Hai ca thử bổ sung xác nhận bốn nhà mẫu đầm lầy có cửa, giường, đèn và rương, cùng sân lò rèn mẫu rộng năm block và cao ba block. [Nhật ký kho báu](docs/test-reports/2.4.0/performance.txt) · [Ca thử nhà và lò rèn](docs/test-reports/2.4.0/candidate-furnishings.xml)

Bản sao thế giới 2.3.0 qua lượt nâng cấp và khởi động lại bằng JAR bàn giao. Đã đối chiếu lãnh thổ 512 × 512 block, chủ sở hữu, hồ sơ cư dân, UUID, công trình và dữ liệu rương. [Báo cáo nâng cấp](MIGRATION_REPORT.md) · [Biên bản kiểm tra save](docs/test-reports/2.4.0/legacy-upgrade.md)

Phạm vi chưa kiểm đủ gồm định tuyến về lò rèn từ mọi vị trí, thao tác nghề trong toàn bộ biome, ánh sáng từng ô trong thành, nhiều thành cùng hoạt động và kết nối xác thực Microsoft qua Internet. Các mẫu về thời gian tick dùng một người chơi trong một thành. [Báo cáo hiệu năng](PERFORMANCE_REPORT.md)

## Fabric 2.3.0 cho Minecraft Java 26.3

**39/39 GameTest đạt** trên Minecraft Java 26.3 và Fabric Loader 0.20.0, chạy bằng launcher Fabric độc lập. Đối chiếu đúng SHA-256 `77f100ab9031a6676c57148226bfd9882b700ef58fa5eaffe89116b530d0f3f4`. Mã kiểm thử được nạp riêng bên cạnh JAR phát hành. [XML GameTest](docs/test-reports/2.3.0/packaged-gametest.xml)

Dedicated Server 0.20.1 báo `Done` ở cả lượt tạo thế giới và lượt mở lại. Hai tiến trình nhận diện mod 2.3.0, tải dữ liệu, lưu thế giới và thoát mã 0. [Log Dedicated Server](docs/test-reports/2.3.0/dedicated-runtime.txt)

Hai Fabric Client cùng dùng đúng JAR, kết nối đồng thời một Dedicated Server thử qua localhost. Một client chọn `en_us`, một client chọn `vi_vn`. Cùng dữ liệu khách hiển thị `Independent · Visitor` và `Độc lập · Khách` theo từng client, kể cả lý do khóa do server gửi. Đã mở trang Tuyển mộ và kiểm tra 22 loại NPC, bốn trang, giá và số Emerald hiện có. Trang chi tiết Nông dân hiển thị giá 8 Emerald, nơi làm việc cần thiết và lý do khóa. Trang phòng thủ hiển thị tầm 10 block và điều kiện để chỉ định lính. Phép thử bằng Minecraft API xác nhận `ja_jp`, dự phòng tiếng Anh và giữ nguyên tên người chơi nhập khi đi qua gói tin. [Client tiếng Anh](docs/test-reports/2.3.0/en-overview.png) · [Client tiếng Việt](docs/test-reports/2.3.0/vi-overview.png) · [Tuyển mộ](docs/test-reports/2.3.0/vi-recruitment.png) · [Nông dân](docs/test-reports/2.3.0/vi-farmer.png) · [Phòng thủ](docs/test-reports/2.3.0/en-defense.png) · [Bản địa hóa](docs/test-reports/2.3.0/locale-and-wire.txt)

Đã thành lập TestRealm qua kết nối này bằng hai lần chọn khối. Màn hình xác nhận ghi diện tích 56 block². Sau khi server xử lý, người sáng lập có Ruby và vương quốc có một khu lãnh thổ. Trong cùng vùng, người sáng lập chọn hai đầu dãy gạch đá `(41,-60,41)` và `(46,-60,41)`, xem lại và đăng ký `TestWall`. Trang phòng thủ tải lại có đoạn tường vừa tạo. Tệp `border_defense.dat` vẫn chứa đoạn tường sau khi server dừng sạch. Nhân vật khách ở Survival đi bộ qua ranh giới chưa có tường tại X 40. Server ghi vị trí X đổi từ 38,50 lên 43,89 với Z giữ ở 44,50. [Xem lại lãnh thổ](docs/test-reports/2.3.0/en-founding-review.png) · [Sau khi thành lập](docs/test-reports/2.3.0/en-founded.png) · [Xem lại tường](docs/test-reports/2.3.0/en-wall-review.png) · [Tường đã đăng ký](docs/test-reports/2.3.0/en-wall-registered.png) · [Log hai client](docs/test-reports/2.3.0/dual-client-loopback.txt)

Nâng cấp bản sao save 2.2.0 và mở lại bằng tiến trình Fabric mới đều đạt, mỗi lượt 1/1 ca. Đã đối chiếu UUID, kho, lãnh thổ, cư dân, huy hiệu và bản sao nguyên byte của file lãnh thổ trước chuyển đổi. [Báo cáo nâng cấp dữ liệu](MIGRATION_REPORT.md)

| Hạng mục | Phạm vi |
|---|---|
| Biên giới và tài sản | Đi bộ, bay, qua hầm, cưỡi, dịch chuyển và dùng ngọc Ender. Thu hồi quyền giữ nguyên vị trí. Đá và đất tự nhiên sâu có thể đào. Kho và khối công trình vẫn được kiểm tra quyền, đạn bay qua ranh giới và chỉ bị kiểm tra khi va chạm. |
| Phòng thủ | Đăng ký tường và khoảng cách cả hai bên. Một lính truy đuổi người xâm nhập qua cổng thật, ngừng đánh sau khi cấp quyền, tiếp tục khi thu hồi. Ca thử kiểm tra cả Zombie và Skeleton, không đánh đồng minh, động vật vô hại hoặc NPC trung lập. |
| Quyền và cổng | Cấp và thu hồi từ hành động Quản lý quyền ra vào, quyền cũ có hiệu lực trực tiếp. Cổng đóng dùng va chạm Minecraft. Chiếm cổng mở vật lý cho mọi thực thể, hòa giải và hết hạn đóng lại. |
| Chiến tranh và chủ quyền | Liên minh cần hai phía. Một lần nhấp chưa thể chiếm thủ đô và thiếu lính không thể bắt đầu. Giữ điểm đủ thời gian chuyển vùng có cùng UUID, sắt được chuyển một lần, dân thường đủ điều kiện gia nhập và quân đối phương được giải ngũ. |
| Tuyển mộ | Khay Emerald, thiếu tiền, hoàn tiền khi hủy, lấy đúng giá, giữ UUID và chặn yêu cầu lặp. Ca thử xét giới hạn dân số, điểm nhận quân, trừ tài nguyên huấn luyện, lính nỏ và công dân được huấn luyện. |
| Thành tự sinh | Kiểm tra sơ đồ các khu, khoảng cách điểm sinh, ghép khoảnh và giới hạn tham chiếu chunk ở bề rộng 192 đến 640 block. Chạy terrain thật cho hồ sơ Large trên seed 42. [Báo cáo hiệu năng](PERFORMANCE_REPORT.md) · [Tường và cổng tự sinh đã lưu](docs/test-reports/2.3.0/native-city-border.txt) |
| Hồi quy | Que Chỉ Huy và xác thực yêu cầu, mô hình dân làng và tên cũ, vũ khí và giáp xác sống, enchantment, Mending, ba kỹ năng Iron Golem, kho sắt sửa golem, chiếm lâu đài và kế vị khu định cư. |

### Phần còn lại

- Chưa có lựa chọn lập vương quốc phụ thuộc, bổ nhiệm người cai trị mới sau chiếm đóng hoặc quản lý tù binh. Hai chế độ hiện có là tiếp nhận vùng cùng dân thường đủ điều kiện và tiếp nhận vùng dưới dạng căn cứ. Quân bại trận được giải ngũ.
- Cả 13 tệp ngôn ngữ có 604 khóa. Tiếng Anh và tiếng Việt phủ bộ khóa này. Mỗi ngôn ngữ còn lại có 413 bản dịch và 191 giá trị dự phòng tiếng Anh, chủ yếu ở chỉ dẫn và thông báo mở rộng. Thông báo gốc của một số thao tác cũ vẫn trả nguyên văn. Tên người chơi và tên vương quốc do người chơi đặt được giữ nguyên.
- Chưa chơi thử bằng chuột từng nút và từng nghề. Thử đồ họa, thử server và ca GameTest bao phủ các luồng được ghi trong báo cáo này.
- Chưa đo TPS khi toàn bộ quân và dân của một thành lớn đều hoạt động. Chưa thử xác thực Microsoft qua Internet, Windows hoặc tương thích cùng các mod khác.

## Fabric 2.2.0 cho Minecraft Java 26.3

Các lượt kiểm thử sản phẩm đối chiếu SHA-256 `192d1288aff796e786f13d6dcf25b6beb994d45b8030835177bc3a8897242575`. Môi trường dùng Java 25 và Fabric API 0.167.0+26.3. [Báo cáo build](BUILD_REPORT.md)

GameTest trên server Fabric độc lập nhận diện đúng JAR, chạy **31/31 ca đạt** với Loader 0.20.0 và thoát mã 0. Bộ thử được nạp riêng, bên cạnh JAR phát hành. Ca di chuyển có kiểm tra vị trí người cưỡi khi ngựa dịch chuyển bên dưới vùng bảo vệ giới hạn Y. [XML kiểm thử JAR](docs/test-reports/2.2.0/packaged-gametest.xml)

Máy chủ Dedicated độc lập dùng Loader 0.20.1. Cả lần tạo thế giới và lần mở lại đều nhận diện 2.2.0, báo `Done`, nạp dữ liệu mod, lưu thế giới và thoát mã 0. [Log khởi động và mở lại](docs/test-reports/2.2.0/dedicated-runtime.txt)

Client đồ họa Loader 0.20.0 đã kết nối Dedicated Server Loader 0.20.1 qua localhost. Hai máy dùng cùng SHA-256. Đã kiểm tra di chuyển qua mạng, nhận Que Chỉ Huy lúc đăng nhập và mở bảng quản lý bằng nhấp phải. Server thử nghiệm chỉ nghe loopback, dùng tài khoản thử cục bộ. [Que Chỉ Huy trên Dedicated](docs/test-reports/2.2.0/dedicated-stick.png) · [Bảng quản lý trên Dedicated](docs/test-reports/2.2.0/dedicated-dashboard.png) · [Log kết nối và di chuyển](docs/test-reports/2.2.0/dedicated-loopback.txt)

Trên chính kết nối Dedicated này, đã nhấp trái góc thứ nhất và nhấp phải góc thứ hai tại `(40,-61,40)` và `(47,-61,46)`. Màn hình xác nhận ghi 8 × 7, diện tích 56 block², màu Amber, biểu tượng Shield và toàn bộ độ cao. Sau xác nhận, vương quốc LoopFrontier có một vùng và nhân vật lên Ruby. [Góc đầu](docs/test-reports/2.2.0/dedicated-first-corner.png) · [Xem lại vùng](docs/test-reports/2.2.0/dedicated-founding-review.png) · [Kết quả thành lập](docs/test-reports/2.2.0/dedicated-founded.png)

Bản sao thế giới 2.1.0 đạt **4/4 ca** ở hai tiến trình. Kiểm tra kho cũ, vùng sở hữu, tám UUID cư dân, hiệu lực huy hiệu, tài khoản quyền Diamond và Wanderer giữ nguyên UUID, Copper cùng lệnh đi theo sau khi mở lại. [Báo cáo migration](MIGRATION_REPORT.md)

| Hạng mục | Phạm vi kiểm tra |
|---|---|
| Que Chỉ Huy | GameTest kiểm tra vật phẩm riêng, hiệu ứng lấp lánh, màu tên, không có enchantment và không có độ bền. Kiểm tra tài nguyên xác nhận model dùng texture gậy và công thức gậy + ngọc lục bảo. |
| Phân quyền | GameTest thử nonce khác, gửi lại cùng số thứ tự, thao tác chưa cấp, giá trị ngoài danh sách, thiếu xác nhận, giả mạo UUID huy hiệu, huy hiệu bị thu hồi, quyền của thợ cấp cao và quyền của sĩ quan được giao một lính. |
| Lãnh thổ | GameTest thử biên hình chữ nhật, khác dimension, giới hạn Y, vùng chồng lấn, quyền kế thừa theo chunk, chuyển quyền và sao lưu. |
| Bảo vệ | GameTest thử di chuyển trên mặt đất, khi bay, trong hầm, khi có phương tiện, teleport, đăng ký động vật, quyền của thành viên, thiệt hại do mũi tên và nổ, container và tương tác với khối. |
| Cổng và công thành | GameTest thử thay đổi trạng thái khối cổng, lính gác đã huấn luyện, khách có giấy phép theo cổng và vùng, mở lối chỉ khi đánh chiếm, chặn đi sang vùng liền kề, chấm dứt quyền khi hòa, kiểm tra giữ điểm và xác nhận sáp nhập. |
| Wanderer và quân đội | GameTest dùng NPC xuất hiện tự nhiên để kiểm tra chiêu mộ có thanh toán, giữ UUID, Copper, nhận việc khai thác thật, huấn luyện thành lính và trang bị được chuyển vào thùng khi giải ngũ. |
| Hồi quy | Kiểm tra lại dân làng, võ trang Zombie/Skeleton, Mending, độ bền, lính cung/nỏ, công trình NPC, chiếm ngai, Iron Golem và sắt dùng để sửa chữa. |


### Kiểm tra đồ họa trong quá trình phát triển

- Kiểm tra sáu cấp huy hiệu trên cư dân thật từ một bản sao thế giới Swamp. Bản `c1f577f7` dùng mô hình dân làng vanilla. Bản `332f0203` dùng mô hình tùy chỉnh với giáp Netherite. Mã hiển thị huy hiệu và tài nguyên giữ nguyên trong các build sau hai lượt quan sát này. [Mô hình vanilla](docs/test-reports/2.2.0/ranks-vanilla-model-client.png) · [Huy hiệu trên Netherite](docs/test-reports/2.2.0/ranks-armored-client.png)
- Màn hình thử riêng đã gửi yêu cầu qua kết nối Fabric để kiểm tra tìm kiếm, bản đồ, lý do khóa, vòng lệnh nhanh, bước xác nhận và Escape. Bộ kiểm thử xác thực gói tin của bản đóng gói trực tiếp kiểm tra nonce, số thứ tự, lựa chọn hợp lệ và yêu cầu xác nhận.

### Phạm vi còn lại

- Chưa hỗ trợ chuyển ngôi giữa hai tài khoản người chơi hoặc tạo nhiều quân đoàn có tên và biên chế riêng. Có thể chọn từng lính được giao hoặc cả nhóm đủ quyền. Kế vị vua NPC đã qua kiểm thử hồi quy.
- Chiêu mộ kiểm tra sức khỏe, nguy hiểm xung quanh, quyền của người tuyển và chỉ tiêu dân số. Các lựa chọn thanh toán hiện dùng bánh mì, vàng hoặc ngọc lục bảo. Chưa có hình thức chiêu mộ bằng nhà hoặc đề nghị việc làm.
- Hành vi nghề dân sự đã gắn với điểm làm việc. Kiểm thử tự động có xác nhận khai thác thực tế và huấn luyện. Chưa chơi thử từng nghề, từng kiểu mệnh lệnh, mọi biome, chiến dịch dài hoặc tải lớn. Một số nhãn do máy chủ sinh vẫn dùng tiếng Anh.
- Kiểm soát sinh quái được thử ở cơ chế quyết định spawn. Chưa đo tỷ lệ spawn đêm dài hoặc TPS trên máy chủ đông người. Kiểm tra quyền với gói tin sai dùng ca kiểm thử bộ xử lý, chưa có đợt thử tải nhiều client chủ động gửi gói tin sửa đổi.
- Các lần mở và nâng cấp dùng thế giới thử nghiệm hoặc bản sao. Windows, tài khoản Microsoft trực tuyến và máy chủ qua Internet chưa được thử trong môi trường này. [Báo cáo migration](MIGRATION_REPORT.md)

## Fabric 2.1.0 cho Minecraft Java 26.3

JAR có SHA-256 `c4371d4224e7c8df3321213449cc227a1adf9d49fa2a6f01a7a8c13859d41e9f`. Build sạch, kiểm tra đóng gói và các bộ kiểm thử lõi đã đỗ trên Java 25. [Báo cáo build](BUILD_REPORT.md)

| Hạng mục | Kết quả kiểm thử |
|---|---|
| GameTest với đúng JAR phát hành | 18/18 đạt trên Fabric độc lập, Loader 0.20.0 và Fabric API 0.167.0+26.3. Các bài kiểm tra bao gồm lệnh và quyền quản trị, chiều cao 1,85 block và tầm mắt 1,62 block, gỡ tên cũ, registry sinh làng, quân sự, Golem, kế vị và chiếm đóng. [XML của bộ kiểm thử](docs/test-reports/2.1.0/kingdoms-2.1.0-packaged.xml) |
| Hồi quy quân đội và xác sống | Đã kiểm tra trang bị hợp lệ và enchant tối đa của 12 vai trò, giới hạn dân thường và trẻ em, giáp theo biome, lính cưỡi ngựa, đi tuần và sát thương thật từ cung, nỏ. Các bài thử Zombie, Skeleton, độ bền, Mending và chiếm lâu đài xác sống tiếp tục đạt. |
| Iron Golem trên máy chủ | Năm GameTest đạt. Xác nhận chỉ số, cập nhật golem cũ, ba kỹ năng, bảo vệ đồng minh, hồi chiêu, trạng thái được lưu, rút lui dưới ngưỡng, chờ thợ rèn và sắt, tiêu thụ tài nguyên và quay lại phòng thủ. |
| Chính quyền khu định cư | GameTest xác nhận ba đòn đánh hợp lệ của một vương quốc khác kích hoạt tuyên chiến, ngai trống có thời gian chờ trước khi bổ nhiệm người kế vị và giữ ngai đủ 600 tick chuyển cư dân, lãnh thổ và kho. |
| Dedicated Server độc lập | JAR phát hành khởi động bằng launcher Fabric chính thức với Loader 0.20.1 và Fabric API 0.167.0+26.3. Máy chủ báo `Done`, nạp lại đủ 45 dân làng và 2 golem ở Swamp, ghi thế giới ra đĩa và thoát với mã 0. |
| Sinh vương quốc | Trên seed 42, bản tích hợp sinh Plains và Swamp trong chunk mới. Dữ liệu chunk xác nhận mỗi điểm có một khóa structure, năm cổng đóng, tường có lối đi, nền đỡ, quảng trường và lò rèn. JAR cuối nạp lại cả hai và tìm được bằng `/locate`. |
| Tài nguyên công trình | Minecraft 26.3 đọc 91 mẫu NBT cho cả bảy biome. GameTest bố trí công trình kiểm tra mẫu có thành, cổng, ngai, tầng hai, lò rèn, vị trí quặng và gỗ, thùng kho cùng các marker. [Kết quả GameTest công trình](docs/test-reports/2.1.0/kingdoms-2.1.0-structures.xml) |
| Java Client và Multiplayer | Client đồ họa dùng Loader 0.20.0 và Java 25 đã nạp thế giới Singleplayer và kết nối Dedicated Server Loader 0.20.1 qua loopback. Khu Swamp có 45 dân làng, gồm vua và quân đồn trú, cùng 2 Iron Golem. [Sân thành](docs/test-reports/2.1.0/kingdoms-2.1.0-swamp-gate.png) · [Toàn cảnh](docs/test-reports/2.1.0/kingdoms-2.1.0-swamp-castle.png) |
| Đồ họa dân làng | Quan sát người chơi và dân làng đứng cùng mặt đất. Hộp va chạm, tầm mắt và mô hình trẻ em khớp khi bật hiển thị hitbox. Dân làng thử có tên tùy chỉnh và chế độ hiện tên, mặc định tên vẫn ẩn. Vua thử hiển thị vương miện, trang phục và áo choàng. [Chiều cao](docs/test-reports/2.1.0/kingdoms-2.1.0-villager-player-height.png) · [Hitbox](docs/test-reports/2.1.0/kingdoms-2.1.0-villager-hitboxes.png) · [Vương miện](docs/test-reports/2.1.0/kingdoms-2.1.0-royal-front.png) · [Áo choàng](docs/test-reports/2.1.0/kingdoms-2.1.0-royal-cape.png) |
| Nâng cấp làng và lưu dữ liệu | Lượt khảo sát giữ nguyên khối. Xác nhận bị chặn bởi obsidian mới đặt. Lượt xác nhận hợp lệ tạo thành trì và lưu đúng tám UUID dân làng, chọn vua từ chính nhóm đó. Tiến trình server mới nạp lại tám cư dân, cấu trúc gốc 95 mảnh, hai marker, dân làng đã gỡ tên và golem cũ 300 HP. [Nâng cấp](docs/test-reports/2.1.0/kingdoms-2.1.0-legacy-upgrade.xml) · [Khởi động lại](docs/test-reports/2.1.0/kingdoms-2.1.0-legacy-restart.xml) |
| Hiệu ứng và sửa chữa Iron Golem | Trong Singleplayer đồ họa, đã quan sát bụi va chạm của Địa Chấn, ánh vàng Hộ Vệ và tư thế đánh khi Xung Phong. Golem liên kết với thợ rèn hồi từ 60 lên 300 HP, trở lại tuần tra và dùng hết 10 sắt đã nộp. [Ba kỹ năng](docs/test-reports/2.1.0/kingdoms-2.1.0-golem-abilities.jpg) · [Video sửa chữa](docs/test-reports/2.1.0/kingdoms-2.1.0-forge-repair.mp4) · [Máu và kho sắt](docs/test-reports/2.1.0/kingdoms-2.1.0-forge-stock.jpg) |

Các ảnh client, phiên loopback và lượt nâng cấp làng cũ dùng bản dựng 2.1.0 có SHA-256 bắt đầu bằng `2d6e4884`. Ảnh và video Golem dùng bản dựng tích hợp `93ef0861`. Các lượt quan sát đó diễn ra trước lần siết điều kiện liên kết đúng nghề và hiệu chỉnh đường tên của lính cung.

### Phạm vi và giới hạn còn lại

- Ba quy mô dùng chu vi 61 × 61 block. Quy mô thay đổi khối lâu đài và giới hạn dân số. Bộ sinh có thể bỏ qua địa hình quá dốc hoặc ngập sâu. Thế giới thực đã thử sinh tự nhiên trên Plains và Swamp. Năm vùng còn lại đã qua kiểm tra registry và tài nguyên.
- Cổng chính mở thủ công. Quân phòng thủ giữ chốt, tuần tra, báo động và truy đuổi trong giới hạn. Chiến dịch tiến công nhiều vương quốc NPC, đầu hàng tự động và quản lý tù binh chưa hoàn thiện. Lâu đài xác sống, quân đồn trú và chiếm đóng của bản trước vẫn có kiểm thử hồi quy.
- Lệnh nâng cấp làng cũ cần quản trị viên, đất trống và các chunk đang tải. Nó thêm thành trì cạnh làng và tiếp nhận dân cư hiện có. Việc nâng cấp toàn bộ đường sá và nhà cũ thành bố cục thành mới chưa được hỗ trợ.
- Chưa đo TPS khi nhiều vương quốc cùng hoạt động trong thời gian dài. Chưa thử Windows, nhiều người chơi đồng thời, server công khai hoặc modpack của người dùng.

## Fabric 2.0.1 cho Minecraft 26.3

| Hạng mục | Kết quả |
|---|---|
| Môi trường nền sạch | Hai lượt GameTest trên thế giới mới đều đỗ `minecraft:always_pass`. Lượt đầu chạy Vanilla 26.3. Lượt sau dùng Fabric Loader 0.20.1, Fabric API 0.167.0+26.3 và mô-đun GameTest chính thức. [XML Vanilla](build/reports/kingdoms-2.0.1-baseline-vanilla.xml) · [XML Fabric API](build/reports/kingdoms-2.0.1-baseline-fabric-api.xml) |
| Build sạch, kiểm tra JAR và bộ kiểm thử lõi | Đỗ trên Linux và Java 25. |
| GameTest Minecraft | Đỗ 5/5 trên Loader 0.20.1 qua Gradle. Cả năm test của mod và một test Vanilla đỗ với JAR phân phối trên Loader 0.20.0. |
| Trang bị Zombie/Skeleton, độ bền và Mending | GameTest xác nhận trang bị xác sống, bảo vệ vũ khí và loại Mending trong khi giữ enchant khác. |
| Tạo và chiếm lâu đài | GameTest xác nhận vị trí kiểm soát, quân đồn trú và chiếm đóng. |
| Dedicated Server và Fabric Client | Trình khởi chạy máy chủ chính thức với Loader 0.20.1 báo `Done`. Client đồ họa dùng Loader 0.20.0, runtime Microsoft Java 25 và cùng JAR 2.0.1 đã vào qua loopback. |
| Lệnh và chiếm chunk qua kết nối thực | Tạo `QARealm`, chiếm một chunk và đọc lại thống kê. Kết quả `/kingdom info` xuất hiện trong cửa sổ chat của client. [Ảnh phiên localhost](build/reports/kingdoms-2.0.1-localhost.png) |
| Dân làng trong bản sao thế giới đã tạo sẵn | Client 2.0.1 mở bản sao của thế giới thử có từ trước khi cài mod. Quan sát mô hình hai tay độc lập, nam và nữ, trẻ em, trang bị và đủ bảy vùng Plains, Desert, Savanna, Taiga, Snow, Swamp và Jungle. [Ảnh kiểm thử](build/reports/kingdoms-2.0.1-villagers.png) |
| Lưu và khởi động lại | Máy chủ dừng sạch, khởi động lại với cùng JAR và nạp một vương quốc. Dữ liệu lưu giữ đúng `QARealm` và chunk Overworld `(0, -1)`. |
| Cấu hình chưa xác nhận | Máy Windows, xác thực tài khoản trực tuyến, nhiều người chơi đồng thời, các mod khác và thế giới thật của người dùng. |

Ngoại hình dân làng lấy từ UUID, tuổi, kiểu vùng, nghề và trang bị của thực thể Vanilla. Minecraft đồng bộ thực thể và trang bị. Hồ sơ gia đình, quân đội và lệnh điều quân được quản lý ở máy chủ. Phiên kết nối xác nhận phản hồi lệnh trong chat. Đồng bộ toàn bộ trạng thái gia đình và NPC giữa nhiều người chơi chưa được kiểm thử.

Xem [BUILD_REPORT.md](BUILD_REPORT.md) để biết các cấu hình lỗi đã tái hiện và phiên bản dependency. Hai báo cáo GameTest là [Loader 0.20.1 qua Gradle](build/reports/kingdoms-2.0.1-gametest.xml) và [JAR phân phối trên Loader 0.20.0](build/reports/kingdoms-2.0.1-packaged-loader-0.20.0.xml).

## Fabric 2.0.0 cho Minecraft 26.3

Các kết quả dưới đây được ghi khi bàn giao 2.0.0. Đợt kiểm tra lại JAR 2.0.0 và các lỗi phụ thuộc nằm trong [BUILD_REPORT.md](BUILD_REPORT.md).

| Hạng mục | Kết quả |
|---|---|
| Phiên bản Fabric | Mẫu chính thức cho 26.3 dùng Fabric Loader 0.20.1, Fabric API 0.167.0+26.3, Java 25 và Gradle Wrapper 9.8.2. [Cấu hình mẫu](https://github.com/FabricMC/fabric-example-mod/blob/26.3/gradle.properties) · [Gradle Wrapper của mẫu](https://github.com/FabricMC/fabric-example-mod/blob/26.3/gradle/wrapper/gradle-wrapper.properties) |
| Kết nối dependency | Sau khi cập nhật mạng, Fabric Maven và Fabric Meta đều trả HTTP 200. Gradle đã tải dependency chính thức. |
| Mô hình Java | `./gradlew --offline --no-daemon -PcoreOnly :core:check` đỗ trên Gradle 9.8.2: kiểm tra blueprint, bốn kịch bản vương quốc và các nhóm quản lý hồ sơ NPC. |
| Build chính | `./gradlew clean build` đỗ trên Linux với Gradle Wrapper 9.8.2, JDK 25 và Loom 1.19.6 do cấu hình `1.19-SNAPSHOT` phân giải. Đã xác minh cấu trúc ZIP, metadata Fabric, 73 lớp và 105 texture trong JAR. |
| Kiểm tra chữ ký Java | Đỗ riêng cho source set máy chủ, client và GameTest khi đối chiếu với bytecode Minecraft 26.3, module Fabric API đã phát hành và Mixin. Lần kiểm tra cuối dùng Fabric Loader 0.20.1 biên dịch từ mã nguồn chính thức. Đây là kiểm tra tĩnh ngoài Loom. |
| GameTest | `./gradlew runGameTest` đỗ 5/5 với Fabric Loader 0.20.1 và Minecraft 26.3. Đã kiểm tra lệnh vương quốc, các biến thể xác sống, độ bền, loại Mending khỏi sách và chiếm lâu đài có quân đồn trú. Kết quả XML nằm trong `build/reports/kingdoms-game-tests.xml`. |
| Dedicated Server | Máy chủ Minecraft 26.3 với Fabric Loader 0.20.1 biên dịch từ mã nguồn chính thức, Fabric API 0.167.0+26.3 đã phát hành và lớp mod chẩn đoán đã nạp world data và báo `Done` trên loopback. Trình khởi chạy máy chủ Fabric chính thức cũng đã nạp JAR Loom, nhận diện mod và tạo cấu hình trước khi dừng ở bước yêu cầu chấp thuận EULA. |
| Registry enchantment | Đọc registry datapack của Minecraft 26.3 và chạy bộ chọn enchant trên 19 loại trang bị. Đỗ kiểm tra cấp tối đa, đúng loại vật phẩm, tương thích và không có Mending hoặc lời nguyền. |
| Quy tắc vật phẩm | Probe bằng registry Minecraft 26.3 xác nhận các vũ khí tầm xa, đinh ba và chùy được phục hồi mặc định, cuốc và mũ giáp chỉ được bảo vệ khi bật tùy chọn. Xóa Mending ở cả hai component và giữ Sharpness. Probe chưa áp dụng Mixin. |
| Worldgen lâu đài | Máy chủ Minecraft 26.3 đã tải datapack, tìm được lâu đài mới, thấy đúng một marker, ba Zombie, hai Skeleton và khối vàng ở điểm kiểm soát. GameTest Fabric chẩn đoán đã xác nhận quân đồn trú và chiếm điểm kiểm soát. |
| Kiểm tra thực thể trên máy chủ chẩn đoán | Triệu hồi 13 biến thể Zombie và Skeleton, gồm hai dạng trẻ em. Kiểm tra đủ 65 vị trí giáp và vũ khí bằng dữ liệu thực thể. Tất cả đạt cấp trang bị và enchant yêu cầu. |
| Độ bền và Mending trong runtime chẩn đoán | Đỗ 200 lượt thay đổi độ bền trên 10 mẫu vũ khí. Giáp và cuốc vẫn hao mòn mặc định. Lệnh Mending bị từ chối, sách cũ giữ Sharpness và giao dịch Librarian được đổi sang Protection. |
| Lưu và khởi động lại | Máy chủ chẩn đoán dừng sạch rồi nạp lại đúng tên vương quốc thử, 17 lương thực và chunk đã nhận. |
| Multiplayer, localhost và server online | Chưa kiểm thử kết nối nhiều client, đăng nhập từ client vào Dedicated Server hoặc server công khai. |
| Kiểm tra trực quan dân làng | Client Minecraft 26.3 dùng Fabric Loader 0.20.1 và Fabric API 0.167.0+26.3 đã nạp chính JAR Loom ở trên, vào thế giới Singleplayer thử nghiệm và hiển thị bảy vùng, người lớn và trẻ em, tay độc lập, giáp và công cụ. Ảnh kiểm thử nằm tại `build/reports/villagers-fabric-26.3.png`. |

SHA-256 của `kingdoms-of-minecraft-fabric-26.3-2.0.0.jar` là `bbdc7c82858083d78ec76719856e5dbee82bb6527b4f4693ee2a2691b35f4e89`.

## Trạng thái tính năng ở đợt chuyển sang Fabric 2.0.0

| Tính năng | Tình trạng xác nhận cho Fabric |
|---|---|
| Lệnh, tài nguyên, lãnh thổ, ngoại giao và lưu dữ liệu vương quốc | Mô hình Java và dữ liệu từ dự án được dùng lại. Cần xác nhận lệnh, quyền hạn và tải lại thế giới trên Fabric. |
| Chiêu mộ, gia đình, huấn luyện, nông dân, xây theo bản thiết kế | Cơ chế từ bản trước được chuyển vào lớp tích hợp Fabric. Cần kiểm thử lại trong game. |
| Zombie và các biến thể, Skeleton và các biến thể | Có lớp trang bị bốn món giáp Diamond/Netherite và vũ khí, cùng kiểm tra tự trang bị lại theo lịch. Mục tiêu là các lớp Vanilla dạng người `Zombie`, `Giant` và `AbstractSkeleton`. Bao gồm Parched và Zombified Piglin. Các thú cưỡi và động vật xác sống dùng cơ chế riêng của Minecraft. Biên dịch riêng module đã đỗ. Triệu hồi qua lệnh trên máy chủ Fabric chẩn đoán đã đỗ. Còn cần kiểm thử sinh tự nhiên, trứng, bẫy sinh quái, chuyển đổi và nâng cấp thực thể cũ. |
| AI cận chiến và tầm xa, cân bằng vật phẩm rơi | Có mã chọn vũ khí theo họ mob, mục tiêu chiến đấu theo loại vũ khí, chỉ số theo cấp bậc và xác suất rơi theo món, chất liệu, enchant và Looting. Chưa thử tấn công/rơi đồ trong game. Chiến thuật bao vây, đội hình và rút lui phối hợp của xác sống chưa hoàn thiện. |
| Độ bền vô hạn và loại Mending | Có Mixin cho độ bền, thuộc tính enchant, vật phẩm cũ, loot và giao dịch. Biên dịch riêng bảy lớp với JDK 25, Minecraft 26.3 và Fabric Mixin đã đỗ. Mixin đã được nạp trong phiên chẩn đoán. Còn cần thử toàn bộ thao tác đe, loot và kho đồ trong bản phát hành. |
| Ngoại hình dân làng | Có model humanoid hai tay, 84 texture cơ sở cho nam/nữ và bé trai/bé gái ở bảy vùng, 14 lớp nghề và bảy lớp quân sự theo vùng. Cách chọn dựa trên UUID, Villager Type và trang bị hiện tại. Biểu hiện ngủ, ngồi khi cưỡi, di chuyển, tay cầm vật phẩm và tư thế chiến đấu dùng model client. Ngoại hình, đồ cầm tay và giáp đã được quan sát trong client Minecraft 26.3. Hoạt ảnh khi đi, ngủ và chiến đấu vẫn cần kiểm thử riêng. |
| Chuyển thế giới cũ | Cần thử một bản sao có dân làng đã giao dịch, thực thể và rương từ bản trước. |
| Lâu đài, đồn trú và chiếm đóng | Có mẫu jigsaw, quân đồn trú, lệnh đặt và kiểm soát điểm vàng theo thời gian. Sinh ở chunk mới đã được xác nhận qua datapack. GameTest xác nhận việc đặt mẫu, quân đồn trú, giữ điểm trong 600 tick và hủy khi rời điểm. |
| Tù binh, vương quốc NPC và chiến tranh giữa nhiều phe NPC | Chưa hoàn thiện. |
| Hiệu năng TPS | Chưa có kết quả đo trên Fabric. |

## Kịch bản xác nhận trong game

1. Khởi động bản Fabric Client và Dedicated Server từ cùng JAR. Kiểm tra log nạp mod và hình ảnh dân làng trên client. Kiểm tra bảy biến thể Plains, Desert, Savanna, Taiga, Snow, Swamp và Jungle, trẻ em và người lớn, hai giới tính, nghề nghiệp, công cụ và chuyển động.
2. Tạo các biến thể xác sống bằng spawn egg và lệnh summon rồi kiểm tra trang bị. Thử Zombie, Baby Zombie, Husk, Drowned, Zombie Villager, Baby Zombie Villager, Skeleton, Stray, Bogged, Wither Skeleton, Parched, Zombified Piglin và Giant. Ghi riêng kết quả spawn tự nhiên, mob spawner và chuyển đổi thực thể.
3. Kiểm tra bốn vị trí giáp, chất liệu, vũ khí, cấp enchantment và tương thích enchantment. Đánh thử từ xa và cận chiến. Thử mất hoặc thay món trang bị, kiểm tra khôi phục và vật phẩm rơi sau khi chết.
4. Trên bản sao thế giới cũ, thử sách nhiều enchantment, đồ đã hao mòn, giao dịch cũ ở Librarian, kho đồ, Ender Chest và item nhận từ loot. Kiểm tra các enchantment hợp lệ vẫn tồn tại. Thử sử dụng từng loại vũ khí nhiều lần và kiểm tra độ bền thực tế.
5. Kết nối hai client đồng thời. Tạo, nhận chunk và giải thể vương quốc trên bản thử. Kiểm tra chiêu mộ, lệnh, gia đình, xây dựng và chiếm đóng. Dùng `stop`, khởi động lại và đối chiếu thực thể, dữ liệu và trạng thái hiển thị trên hai client.

## Kết quả lịch sử

Trước lần chuyển sang Fabric, `./gradlew clean build` và hai GameTest của NeoForge 26.3.0.102 đã đỗ. GameTest kiểm tra lệnh vương quốc cơ bản, vũ khí Zombie và giới hạn rơi vũ khí do mod cấp. JAR lịch sử `releases/kingdoms-of-minecraft-neoforge-26.3-1.0.0.jar` có SHA-256 `79d5e783fa24264bcff2688eab4f20abbaafa503fd298fa73041db50259e7279`. Forge 26.2 trước đó cũng có build và hai GameTest riêng. Các kết quả lịch sử dùng để đối chiếu hồi quy. [Commit lịch sử NeoForge](https://github.com/vuongq303/files/tree/6e303ef57e687d74d5859dccc40012973e1173aa/kingdoms-of-minecraft) · [Bản phát hành lịch sử Forge 26.2](https://github.com/vuongq303/files/blob/3786105d7200730830b8a797ea64c86f25549706/kingdoms-of-minecraft/releases/kingdoms-of-minecraft-1.0.0.jar)
