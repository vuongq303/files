# Nhật ký thay đổi

## 2.29.0 cho Fabric 26.3

- Khảo sát hầm, mỏ và công trình đặt dưới địa tầng trước khi giao thợ và giữ vật liệu. Menu hiển thị trạng thái khảo sát và lý do từ chối tại vị trí đã chọn.
- Kiểm tra lại địa hình trong quá trình thi công. Khi phát hiện nguy hiểm, công trình giữ tiến độ và vật liệu còn lại, còn thợ tìm đường ra vị trí khô ráo và có nền đỡ.
- Mỗi lần vào thế giới, khung chat hiển thị tên mod, phiên bản lấy từ metadata Fabric và thông báo tải thành công theo ngôn ngữ của người chơi.

## 2.28.0 cho Fabric 26.3

- Phân loại ô theo trạng thái thực tế trước khi thi công. Thợ giữ khối đã khớp, đặt trực tiếp vào nước, không khí hoặc lớp phủ có thể thay thế và chỉ đào khi gặp khối rắn cần dọn.
- Thợ ưu tiên đặt sàn theo bản thiết kế, nối giàn từng đoạn từ vị trí đang đứng và giữ nước nguồn khi thu dọn giàn ngập nước.
- Thợ có thể tiếp cận ô ngập bằng lối bơi kiểm tra va chạm, lên lấy hơi khi cần và tiếp tục công trình từ phần đã lưu. Cột giàn hỏng được đổi qua lối có điểm tựa.
- Thợ cập nhật điểm đứng an toàn từ va chạm thực tế để đi xuống bậc thang và phiến đá mà không kích hoạt nhầm cứu hộ hố sâu.

## 2.27.0 cho Fabric 26.3

- Thợ xây nối lối đi từng đoạn qua khoảng trống khi tiếp cận công trường hoặc đào mỏ. Các phần đã thông được giữ trống. Kho chỉ thanh toán vật liệu của bản thiết kế.
- Thợ xây và thợ mỏ giữ nhiệm vụ khi bị rơi. Họ tìm điểm thoát, dựng thang và điểm tựa khi cần, leo bằng va chạm Minecraft và tiếp tục công việc từ tiến độ đã có.
- Nếu thợ chính đang tự cứu và có thợ rảnh, công trình bàn giao phần còn lại cho thợ rảnh. Mỗi công trình vẫn có một người thi công tại một thời điểm.
- Điều khiển leo dùng một mục tiêu độ cao riêng suốt từng đoạn. Máy chủ kiểm tra thang và giàn thực tế, thử tuyến khác khi đường hỏng, ghi nguyên nhân tụt bất thường và chỉ thu dọn các khối tạm khi đã an toàn.

## 2.26.0 cho Fabric 26.3

- Mỗi công trình nhận một thợ xây qua Que Chỉ Huy. Tối đa hai thợ của vương quốc có thể làm hai công trình riêng cùng lúc.
- Tách lượt tiếp cận, dựng giàn, leo, đặt khối và xuống giàn. Khi giàn bị phá hoặc lối leo ngừng tiến triển, thợ bỏ lệnh cũ và thử lối khác. Công trình giữ nguyên tiến độ và vật liệu đã thanh toán.
- Dỡ giàn theo từng cụm có thể kiểm tra. Cụm còn người sử dụng hoặc trải qua chunk chưa tải được giữ lại để xử lý sau.

## 2.25.0 cho Fabric 26.3

- Công trình giữ phân công và tiến độ khi khu vực tạm dỡ tải. Thợ thử vị trí hợp lệ khác khi bị cản và quay lại phần còn dở.
- Giàn giáo tạm có thể được dỡ khi thợ đã đứng trên nền cố định bên cạnh. Thợ hoặc người chơi còn đứng trên giàn vẫn được bảo vệ khi dỡ.
- Dân làng giữ đường đi còn dùng được và làm tiếp nhiệm vụ chính sau khi nghỉ, ngủ hoặc tìm chỗ trú. Việc thử lại đường được giãn theo từng NPC. Khi bị chen đường, dân làng có thể nhường sang lối bên cạnh nếu mặt đất và khoảng trống an toàn.
- Giao và quản lý việc xây từ mục **Xây dựng** của Que Chỉ Huy. Đã bỏ lối tắt xây dựng khi tương tác trực tiếp với thợ.

## 2.24.0 cho Fabric 26.3

- Thợ xây tìm chỗ đứng gần khối, kiểm tra đường nhìn và hướng mặt về vị trí thi công. Khi đổi khối, thợ đổi hướng và tìm chỗ đứng phù hợp.
- Tay phải hiển thị khối sắp đặt hoặc cúp, xẻng, rìu và kéo theo vật cản. Động tác vung tay và âm thanh phát cùng thao tác thực tế.
- Thợ tự dựng và leo giàn giáo tre tạm khi cần tiếp cận vị trí cao. Giàn giáo thuộc công trình và được lưu cùng tiến độ. Kho chỉ thanh toán vật liệu có trong bản thiết kế.

## 2.23.0 cho Fabric 26.3

- Xác nhận trong Que Chỉ Huy huy động ngay một hoặc hai thợ đang rảnh. Nếu chưa có thợ, mọi thợ đang bận hoặc công trường chưa thể bắt đầu, kho giữ nguyên.
- Mục Xây dựng cập nhật giai đoạn thực tế, phần trăm hoàn thành và nguyên nhân tạm dừng. Phần thi công tiếp tục dùng tiến độ và nguyên liệu đã dành riêng.
- Thợ xây thử các vị trí thi công còn tới được khi gặp vật cản. Búa hai mặt phẳng có cán gỗ tối và nhịp chạm đồng bộ với thao tác phá hoặc đặt khối.

## 2.22.0 cho Fabric 26.3

- Tự phân công thợ xây đang hoạt động trong cùng chiều không gian, kể cả ngoài vùng tìm kiếm 32 block cũ hoặc khi chưa có giường. Thợ xây giữ đường đang đi và thử vị trí đứng khác khi đường bị chặn.
- Bảng nguyên liệu cộng theo nhóm tương đương. Công trình thanh toán bằng các biến thể trong kho và vẫn dựng đúng khối, màu và hướng của bản thiết kế. Kho nhận lại đúng loại nguyên liệu chưa dùng khi hoàn trả.
- Búa thợ xây có đầu thép vuông lớn, cán gỗ và góc vung phù hợp với hình dáng mới.

## 2.21.0 cho Fabric 26.3

- Búa thợ xây có đầu kim loại, cán gỗ và động tác riêng khi đập vật cản hoặc đặt khối.
- Mặt tiền tự hướng về phía người chơi khi chọn lối vào. Bản xem trước và xác nhận dùng hướng đã chốt.
- Thợ xây gỡ vật cản trong phần cần thi công, kể cả nền và tầng hầm, rồi đưa vật phẩm rơi vào kho chung. Chi phí đặt khối tiếp tục dùng vật liệu đã dành riêng.

## 2.20.0 cho Fabric 26.3

- Hiển thị biểu tượng, tên và số lượng còn trong kho trên mức cần của từng nguyên liệu khi chọn bản thiết kế. Dòng đủ vật liệu có màu xanh, dòng thiếu có màu đỏ.
- Thu đủ nguyên liệu một lần khi xác nhận và dành riêng cho công trình. Bảng xác nhận hiển thị tên, vị trí, hướng và hai nút. Công trình có thể nằm ngoài lãnh thổ nếu vị trí đáp ứng điều kiện kỹ thuật.
- Kho chung có 360 ô để chứa đủ nguyên liệu trước khi xác nhận các bản thiết kế lớn nhất.
- Giữ tuyến đang đi khi NPC chưa tìm được tuyến thay thế. Dân làng nối các đoạn đường dài, thợ xây giữ điểm tiếp cận còn dùng được, lính và golem chuyển điểm tuần tra sớm hơn, Zombie chuyển giữa áp sát theo nhóm và đánh cận chiến. Bước chân Warden dùng dữ liệu chuyển động nội suy của Minecraft.

## 2.19.1 cho Fabric 26.3

- Nhấp phải bằng tay chính trống để tháo Dây Xích của đúng NPC đang tương tác và nhận lại dây trong túi đồ.
- Dùng Que Chỉ Huy chiêu mộ dân làng đủ điều kiện đang ở trong lãnh thổ với giá 10 Emerald. Chỉ định giường và chọn nghề được thực hiện sau khi dân làng nhận huy hiệu Đồng.

## 2.19.0 cho Fabric 26.3

- Chiêu mộ dân làng đến từ Village bằng Dây Xích tại doanh trại. Chỉ thu 10 Emerald khi gán được giường riêng và dân làng thực sự gia nhập.
- Nâng vương quốc từ cấp 1 đến 30 bằng điểm EXP. Mỏ sâu 20 block dùng cấp vương quốc để mở khóa tài nguyên và hiển thị khối mẫu.
- Cư dân giữ nghề cố định. Công trình tương ứng mở khóa nghề. Tối đa hai thợ xây dùng thức ăn và vật liệu từ kho chung.
- Kho chung chuyển và lưu vật phẩm với dữ liệu Minecraft đầy đủ. Người có quyền cấp trang bị trực tiếp cho chiến binh bằng thao tác nhấp phải.
- Que Chỉ Huy có bốn nhiệm vụ chiến binh. Trang phòng thủ giữ các thao tác chiếm đóng thực địa.

## 2.18.0 cho Fabric 26.3

- Chọn góc thứ hai bằng Que Chỉ Huy để tự động san hình chữ nhật X/Z, tính cả đường biên. Cao độ mặt nền lấy từ góc đầu. Quá trình san dọn toàn bộ nội dung phía trên, đặt khối cỏ trên mặt và chỉ lấp đất nơi cần trong bốn lớp bên dưới.
- Tạm giữ lịch cập nhật chất lỏng trong vùng đang san để nước và dung nham không chảy vào các cột đã hoàn thành. Dòng chảy tiếp tục theo Minecraft khi lượt san kết thúc.
- Hiển thị phần trăm tiến độ và lưu vị trí đang xử lý để tiếp tục sau khi khởi động lại. Nút xác nhận được mở khóa khi san xong. Kiểm tra quyền, giới hạn thế giới và chồng lấn lãnh thổ trước khi nhận việc.

## 2.17.0 cho Fabric 26.3

- Vua nhận sát thương theo quy tắc Minecraft. Cận vệ bảo vệ vua bằng AI chiến đấu. Mũi tên đã rời cung tiếp tục dùng va chạm và sát thương gốc khi người bắn đổi mục tiêu.
- Đặt, phá và dùng khối trong lãnh thổ theo quy tắc Minecraft. Lãnh thổ tiếp tục quản lý quyền sở hữu, nhiệm vụ của quân và công trình.
- Đòn trúng lính phát hiệu ứng kim loại. Dân làng dân sự giữ âm thanh hiện tại.
- Nâng phần thưởng ở rương tự sinh theo từng khu, thêm trang bị phù phép và cho chỉnh tỷ lệ, số lượng đồ quý trong cấu hình máy chủ.
- Hàng đợi AI giải phóng tham chiếu tới lính khi chunk dỡ. Lính cập nhật tốc độ khi giữ lại tuyến đường đang đi.

## 2.16.0 cho Fabric 26.3

- Dựng trực tiếp các mặt gốc của mô hình Warden Golem theo tỷ lệ 16 pixel mỗi block, dùng texture và sáu hoạt ảnh từ Blockbench.
- Chọn góc thứ hai để máy chủ khảo sát và san vùng thành lập theo tọa độ Y của góc đầu. Công việc được chia qua nhiều tick. Xác nhận thành lập sau khi san xong.
- Phải hạ hết hộ vệ hoàng gia của thành NPC trước khi có thể gây sát thương cho vua. Khi người chơi hoặc quân lính đủ điều kiện hạ vua, quyền sở hữu thành chuyển ngay.
- Cổng dùng cơ cấu mở, đóng và khóa vật lý. Bỏ HP chung, thao tác sửa bằng sắt và lớp bảo vệ tài sản dựa trên HP. Cổng tự động theo ngày đêm và báo động. Cánh Cổng Lớn nâng hạ từng hàng.

## 2.15.0 cho Fabric 26.3

- Thêm lệnh hộ tống và dừng hộ tống vào Quân đội, vòng lệnh nhanh và hồ sơ lính. Có thể dừng hộ tống cho cả đội hoặc từng lính.
- Binh lính do người chơi tuyển bắt đầu với huy hiệu Bạc và ô trang bị trống. Người có quyền chỉ huy cấp vũ khí, giáp và khiên bằng cách thả món phù hợp gần lính.
- Trang phục, công cụ và động tác của cư dân bám theo nghề và công việc đang thực hiện.
- Lính hộ tống dùng chung lượt dò mối đe dọa theo người được bảo vệ. Các lượt kiểm tra vật phẩm được giãn theo từng lính. Máy khách tái sử dụng dữ liệu màu huy hiệu và chỉ nhận tín hiệu hoạt ảnh nghề khi cần.

## 2.14.0 cho Fabric 26.3

- Thêm dạng Warden Golem với 297 khối mô hình, texture gốc và sáu hoạt ảnh từ tệp Blockbench. Warden có thêm cử động khi trúng đòn. Golem vương quốc cùng các golem được đăng ký hoặc liên kết lò rèn giữ UUID và dùng cấu hình chiến đấu, kỹ năng, nhiệm vụ và sửa chữa hiện có.
- Đổi vật phẩm Xích Sắt của mod thành Dây Xích, làm từ ba Xích Sắt Vanilla đặt dọc. Dây dẫn được dân làng và golem thuộc vương quốc theo quyền của người chơi. Tháo dây bằng Shift và nhấp phải, kể cả khi đang cầm món khác.

## 2.13.0 cho Fabric 26.3

- Que Chỉ Huy lưu hai góc đã khảo sát. Mở lại để xác nhận từ diện tích đã chọn. Sau khi thành lập, giao diện chuyển thẳng sang quản lý vương quốc.
- Nhấp phải dân làng độc lập để chiêu mộ trực tiếp với giá 10 ngọc lục bảo. Giao dịch cập nhật chính dân làng đó và cấp huy hiệu Đồng.
- Mục tương tác cư dân mở thẳng danh sách nghề hoặc hiển thị nghề hiện tại và các lệnh liên quan. Trang phục và công cụ theo nghề dùng dữ liệu đồng bộ khi đổi nghề. Việc chuyển sang nghề quân sự dùng quân phục và để người quản lý tự cấp giáp.
- Mục Xây dựng mở thư viện mẫu ngay. Sau khi chọn chỗ đặt, có thể xoay hoặc xác nhận từ cùng luồng. Quản lý tiến độ và kho công trình nằm trong mục dự án.
- Cư dân có thể dùng cả hai nửa giường đã phân để bắt đầu ngủ khi đứng phía chân giường và bị khuất đầu giường.

## 2.12.0 cho Fabric 26.3

- Làng Vanilla dùng lại bộ sinh gốc. Các vương quốc NPC 128 × 128 block sinh qua bộ cấu trúc riêng với bảy mã theo vùng. Bộ sinh xét các ứng viên làng gần đó để tránh chồng lấn.
- Dừng sinh Wanderer ngẫu nhiên. Wanderer đã lưu vẫn có thể gia nhập và nhận nhiệm vụ. Người chơi có thể tuyển Wanderer qua Que Chỉ Huy.
- Thêm Xích Sắt làm từ hai hạt sắt và một thỏi sắt đặt ngang. Dân làng đi theo bằng đường đi Minecraft. Giữ Shift và nhấp phải để tháo xích. Liên kết còn trong bản lưu và tạm dừng khi hai bên ở khác dimension.
- Cư dân ưu tiên lệnh di chuyển trực tiếp, về nơi trú khi cần và làm việc ở trạm vào ban ngày. Lệnh quân đội được lưu theo lính hoặc đội đã chỉ định, cùng đích và điểm tuần tra hiện tại.
- Cổng chính và cổng phụ tự sinh dùng lịch ngày đêm và báo động cùng Cánh Cổng Lớn. Ban ngày an toàn mới tự mở. Cổng tiếp tục lưu HP và trạng thái khi chunk được tải lại.

## 2.11.1 cho Fabric 26.3

- Xem báo giá tuyển mộ ngay khi chọn NPC. Máy chủ tìm chỗ an toàn gần người tuyển cho tất cả người trong lô.
- Dân thường và quân tuyển mới chỉ trả Emerald theo giá hiện có. Quân tuyển mới mang huy hiệu Bạc, nhận trang bị và có thể nhận lệnh ngay.
- Cư dân được mời trực tiếp giữ nguyên UUID. Có thể chỉ định nghề, nơi làm việc và giường sau khi tuyển. Huấn luyện một cư dân hiện có giữ thời gian theo cấu hình và chỉ trả Emerald.

## 2.11.0 cho Fabric 26.3

- Mục Xây dựng có thư viện mẫu sinh thành NPC, ảnh thu nhỏ, danh sách vật liệu và mô hình trong thế giới có thể xoay bốn hướng.
- Máy chủ kiểm tra lãnh thổ, tầng hầm, khoảng trống và vật cản trước khi xác nhận. San nền cần được chọn riêng.
- Thợ xây đi đến điểm thi công và dùng nguyên liệu đã nộp vào kho công trình. Mục quản lý hiển thị tiến độ, vật liệu thiếu, số thợ và mức ưu tiên. Có thể tạm dừng, tiếp tục, hủy hoặc sửa chữa.
- Công trình của người chơi đặt rương rỗng. Kho báu và điểm sinh quân thuộc lượt sinh tự nhiên của vương quốc.
- Lệnh tập hợp trong menu Quân đội dùng doanh trại xây xong gần nhất còn thuộc vương quốc và có lối vào đi được. Lệnh tiếp tục dùng điểm tập hợp tại thủ đô nếu chưa có doanh trại phù hợp.

## 2.10.0 cho Fabric 26.3

- Cư dân luân phiên làm việc, về nhà và ngủ theo đồng hồ Minecraft. Mỗi giường hợp lệ được lưu cho một cư dân. Dân chưa có giường tìm chỗ trú và hiện trạng thiếu giường nằm trong mục Dân cư của Que Chỉ Huy.
- Cư dân ưu tiên trú ẩn khi có báo động. Các lệnh dân sự đã giao tiếp tục được ưu tiên trong giờ làm việc. Lịch gác và tuần tra của quân đội hoạt động cả ngày lẫn đêm.
- Cập nhật dân sự theo từng nhóm tick và dùng chỉ mục giường theo chunk. Trạm nghề, mục tiêu cận chiến và đường đang đi được dùng lại khi còn hợp lệ. Mô hình dân làng dùng lại tư thế giữa các lượt dựng thân và trang phục.

## 2.9.0 cho Fabric 26.3

- Ba mẫu nhà 2.8.0 được phân bổ vào các lô nội thành theo vị trí của mỗi vương quốc. Phần mái, ban công và tầng hầm nằm trong diện tích dành riêng cho từng nhà. Lối trước mỗi căn nối với đường chính.
- 24 nghề có công trình riêng với hình dáng, vật liệu, vật trưng bày, trạm nghề và rương tương ứng. Các trạm tiếp tục dùng hệ thống công việc hiện có.
- Các phần công trình dùng chung bố cục đã tính cho cùng vương quốc. Chia việc kiểm tra nghề nghiệp, quân đội và huy hiệu sang các tick khác nhau. Gói đồng bộ huy hiệu chỉ mang thông tin hiển thị và được cập nhật khi nội dung đó thay đổi.
- Lính giữ mục tiêu khi mất tầm nhìn trong thời gian ngắn, giảm tốc khi đến gần tầm cận chiến, phân tán hướng tiếp cận và hạn chế số lần tính đường đổi vị trí bắn. Tuyến tuần tra đang đi được tiếp tục sau giao tranh.
- Thành đã sinh dùng phiên bản bố cục lưu trong thế giới để các phần công trình được tải sau nối đúng với phần đã sinh.

## 2.8.0 cho Fabric 26.3

- Khu nhà dân của thành mới có ba mẫu theo ảnh tham khảo, gồm nhà mái phẳng bậc viền gỗ, nhà gỗ mái chữ A có ban công và nhà khung gỗ mái đồng xanh. Các lô nhà dùng chung mạng đường phố 128 × 128 block của thành.
- Mỗi mẫu có hai tầng sinh hoạt, giường, bàn ghế, sách, chỗ chế tạo và tầng hầm dẫn xuống bằng cầu thang. Đèn treo và đèn gắn vào sàn hoặc trần chiếu sáng các phòng và lối đi.
- Mỗi tầng hầm có một rương vật tư và một rương đồ quý. Nội dung được chọn theo bảng loot và seed của từng rương. Kho đồ nhà dân có mức phần thưởng thấp hơn kho hoàng gia.
- Các thành đã lưu giữ mẫu nhà của phiên bản đã sinh. Việc mở lại thế giới bảo toàn block và dữ liệu rương đã có theo cơ chế lưu của Minecraft.

## 2.7.0 cho Fabric 26.3

- Cổng thành mới có hai tháp đá sáng với mái chóp sẫm, hốc đèn, cầu nối và vòm xây nhiều lớp. Cánh gỗ và song sắt rộng 11 block, cao 6 block và nâng hạ từng hàng.
- Cánh Cổng Lớn chế tạo được và dùng chung 500 HP. Chế độ tự động mở ban ngày khi an toàn và đóng ban đêm hoặc khi có nguy hiểm. Người có quyền quản lý có thể mở, đóng và chuyển về tự động bằng Que Chỉ Huy. Cổng chờ khi lối chuyển động vướng thực thể.
- Máy chủ giữ Que Chỉ Huy khi người chơi bấm phím thả, kéo que ra ngoài túi đồ hoặc chết. Khi hồi sinh với túi đồ đầy, que được trả lại lúc có ô trống.
- Lính giữ vị trí ổn định hơn ở rìa tầm đánh. Cung thủ dò đường bắn và tìm chỗ đứng khác khi có đồng minh chắn trước mục tiêu. Máy khách nội suy chuyển động tay của lính giữa tư thế chạy, đánh và dùng vũ khí.
- Máy chủ chặn sát thương và hiệu ứng bất lợi có nguồn xác định từ thành viên cùng vương quốc hoặc đồng minh. Kiểm tra áp dụng cả khi đạn đến đích sau khi người bắn đã rời vùng tải.

## 2.6.0 cho Fabric 26.3

- Thành tự sinh mặc định rộng 128 × 128 block, với lưới ứng viên cũ, 80 lính, 8 Iron Golem và khu nghề đầy đủ. Thành đã lưu dùng kích thước và mẫu công trình đã ghi.
- Cung điện mới theo ảnh tham khảo có cổng vòm, bốn tháp mái đá sẫm, cờ đỏ và hàng cây thấp. Đại sảnh, phòng của vua và kho báu vẫn trải trên hai tầng nổi và một tầng hầm.
- Zombie và Skeleton mới dùng trang bị, chỉ số và cơ chế rơi đồ Vanilla. Các món nhận diện được là do mod cấp được gỡ khỏi xác sống cũ khi tải. Zombie thường tiếp cận theo nhóm, chia vị trí đánh cổng và có quy mô nhóm sinh ban đêm mặc định 1,5 lần.
- Lính giữ mục tiêu hợp lệ lâu hơn, dùng lại đường đang đi và chuyển hướng bằng bộ điều khiển nhìn của Minecraft. Giảm xung lực va chạm lặp giữa các NPC đang đánh nhau và dùng chung kết quả nhận diện biome khi vẽ dân làng.

## 2.5.1 cho Fabric 26.3

- Cung điện mới có bốn tháp mái vòm cắm cờ, cửa sổ đặt sâu, mặt tiền và ban công có vòm. Đại sảnh, phòng ngai, phòng ngủ vua, phòng bản đồ quân sự và kho báu có nội thất riêng.
- Lính tuần tra trên tường dùng một tuyến khép kín qua các góc, tháp và cầu nối cổng. Lính nội thành theo tuyến riêng qua các khu phố. Lính có thể tiếp tục tuần tra sau giao tranh hoặc khi lối đi khả dụng.
- Lâu đài đã lưu tiếp tục dùng đúng phiên bản kiến trúc của thành đó. Lính tự sinh từ các bản trước nhận tuyến mới theo hồ sơ và UUID hiện có.

## 2.5.0 cho Fabric 26.3

- Họ Zombie chỉ xuất hiện trong khoảng tick 13.000–22.999. Ánh nắng trực tiếp ban ngày giết ngay Zombie đang sống. Zombie đồn trú của lâu đài chờ đến đêm mới xuất hiện.
- Lâu đài mới có hai tầng nổi và một tầng hầm. Tầng trệt là đại sảnh, tầng trên có ngai vàng và phòng vua, tầng hầm giữ kho báu. Giữ nguyên lâu đài đã lưu.
- Thêm bộ cổng chế tạo được. Cổng đặt thành một tấm 7 × 5 block trên nền vững trong lãnh thổ, dùng chung 500 HP. Dùng một thỏi sắt để phục hồi tối đa 100 HP hoặc một bộ cổng mới để dựng lại cổng bị phá.
- Trong chiến tranh, cổng còn HP bảo vệ cư dân, kho và công trình của vùng. Khi phe tấn công phá cổng về 0 HP, họ có thể cướp kho và gây thiệt hại trong vùng. Dựng lại cổng khôi phục bảo vệ.
- Chuyển cả tám chốt của lính canh cổng vào phía trong thành. Thêm đèn lồng và đuốc ở cổng, cầu thang, tháp, lối tuần tra trên tường và đường sát tường.

## 2.4.0 cho Fabric 26.3

- Thu gọn thành tự sinh mặc định còn 256 × 256 block. Vị trí đặt thành xét biome, độ chênh địa hình, nước và lối tiếp cận phía nam trước khi tạo các khoảnh công trình.
- Thêm lâu đài hoàng gia bốn tầng với sân trước, đại sảnh, ngai vàng, phòng hội đồng, khu ở, phòng quân sự và kho báu tầng hầm. Nội thất và vật liệu thay đổi theo biome.
- Thêm dãy nhà ở nhỏ, xưởng theo nghề, chợ, ruộng và khu sửa Iron Golem. Nhà và xưởng dùng block, đồ nội thất và bảng loot Minecraft.
- Tường thành có lối tuần tra trên đỉnh, cầu thang, khe bắn và tháp. Cổng chính phía nam có vòm xây, lối rộng 11 block, khoảng trống cao 12 block và đường dẫn bám theo độ cao địa hình.
- Bố trí đội hình tự sinh mặc định gồm 80 lính và 8 Iron Golem ở tường, cổng, lâu đài và trong thành. Một Iron Golem tuần tra lưu động.
- Ưu tiên bàn nghề đã định cho dân làng được phân công ở thành mới. Golem tìm lò rèn có thợ và có tuyến đi bộ khi rút lui.
- Áp dụng kiểu thành mới trong các chunk mới. Dữ liệu thành cũ tiếp tục lưu kích thước, cư dân và các điểm đóng quân hiện có.

## 2.3.0 cho Fabric 26.3

- Thành phố tự sinh có ba hồ sơ quy mô từ 256 đến 512 block. Khu cư trú, nghề, nông nghiệp, quân sự và cổng được chia theo khu và sinh theo chunk.
- Bỏ toàn bộ cơ chế chặn hay đẩy lùi qua ranh giới. Đoạn tường, vị trí canh gác và cổng vật lý làm điểm tham chiếu cho AI phòng thủ.
- Thêm danh mục quản lý quyền ra vào với thời hạn, ủy quyền và lưu lịch sử. Giấy phép cũ được dùng để nhận diện trực tiếp.
- Thêm tuyển mộ và huấn luyện dùng Emerald tại điểm tiếp nhận thật. Khay thanh toán hoàn lại Emerald chưa dùng.
- Tổ chức lại Que Chỉ Huy thành chín nhóm và tải bản dịch theo ngôn ngữ Minecraft của từng client.
- Chiếm đóng dựa trên điểm kiểm soát, trạng thái quân phòng thủ và thời gian giữ. Thêm liên minh hai phía, tiếp nhận dân thường và giải ngũ quân bại trận.
- Giữ nguyên các thành đã lưu. Thêm sao lưu chuyển đổi dữ liệu quyền và chứng thực dữ liệu nâng cấp.

## 2.2.0 cho Fabric 26.3

- Thêm Que Chỉ Huy, bảng quản lý, giao diện theo đối tượng và vòng lệnh nhanh. Các thao tác chơi được chuyển sang giao diện. Bộ lệnh `/kingdom` còn các thao tác quản trị và chẩn đoán.
- Thêm lựa chọn hai góc, hình chữ nhật theo dimension, tùy chọn độ cao, bản đồ và kiểm tra vùng chồng lấn. Vùng mới có cổng, bảo vệ biên giới và quyền tương tác theo cấp bậc hoặc thẻ khách.
- Thêm cổng vật lý, chốt gác và hành lang vào giới hạn thời gian khi cổng bị đánh chiếm. Có trang quản lý cổng, lính, thẻ khách và xác nhận sáp nhập sau khi giữ điểm phía trong.
- Thêm sáu cấp huy hiệu trên ngực, phân quyền theo UUID, cấp lại, thu hồi, bổ nhiệm quân sự và ủy quyền. Huy hiệu hiển thị trên trang bị của người chơi và cư dân.
- Tách quyền chỉ huy từng lính và toàn đơn vị. Giải ngũ trả trang bị vào thùng kho trong lãnh thổ.
- Sửa cú Xung Phong của Iron Golem có thể ngắt tại điểm va chạm trước khi tính sát thương.
- Thêm Wanderer, nhiều cách trả chi phí chiêu mộ, theo người dẫn đường, di chuyển tới căn cứ và phân công điểm làm việc gắn với block thật.
- Thêm giải ngũ qua thùng quân nhu để gửi trả trang bị đã cấp.
- Giữ định dạng cũ của dữ liệu vương quốc, cư dân và công trình. Thêm dữ liệu lãnh thổ riêng và bản sao lưu trước khi nạp chuyển đổi.

## 2.1.0 cho Fabric 26.3

- Thêm vương quốc trung cổ theo biome với lâu đài, các khu dân cư, nghề nghiệp, quân sự và vua có trang phục riêng.
- Dân làng trưởng thành cao 1,85 block theo mặc định, tính cả hình dáng, hitbox và tầm mắt. Giấu bảng tên theo mặc định và gỡ tên do mod cũ sinh khi tải vào thế giới. Các lệnh quản lý nhận diện công dân bằng UUID.
- Bổ sung quân đồn trú và cơ chế chiếm ngai vàng khi vương quốc mất vua.
- Nâng cấp Iron Golem với ba kỹ năng, rút lui, sửa chữa tại lò rèn và quay lại phòng thủ. Chi phí sửa và thay thế dùng tài nguyên vương quốc theo cấu hình.
- Thêm lệnh quản trị khảo sát và xác nhận trước khi đặt khu định cư hoặc nâng cấp làng cũ. Luồng nâng cấp giữ nhà và UUID dân làng hiện có.
- Giữ Minecraft Java 26.3, JDK 25, Fabric Loader từ 0.20.0 và Fabric API 0.167.0+26.3.

## 2.0.1 cho Fabric 26.3

- Phân phối mod cho Minecraft Java Edition chạy Fabric.
- Hỗ trợ Fabric Loader 0.20.0 với MixinExtras từ 0.5.5. Giữ 0.20.1 là bản khuyến nghị.
- Ghim Fabric Loom 1.19.6, đúng bản mà build 2.0.0 đã dùng.
- Thêm kiểm tra JAR trong Gradle để xác nhận metadata, lớp entrypoint, Mixin và tài nguyên trước khi bàn giao.
- Làm rõ yêu cầu và đích chèn Mixin xác sống.
- Bổ sung hướng dẫn thay bản 2.0.0, kiểm tra dependency và tìm nguyên nhân từ log khởi động.

Xem [báo cáo build](BUILD_REPORT.md) để biết cấu hình đã xác nhận.

## 2.0.0 cho Fabric 26.3

- Chuyển dự án hiện có sang Java 25, Fabric Loader và Fabric API cho Minecraft 26.3. Dùng Loom với tên lớp Minecraft đã công bố và đóng gói lớp client, server trong một JAR.
- Phân tách mã hiển thị dân làng ở client. Duy trì dữ liệu vương quốc, hồ sơ công dân và công trình đã lưu.
- Cấp giáp Diamond/Netherite và vũ khí enchant cho các họ Zombie/Skeleton dạng người, với chiến đấu tầm xa theo vũ khí và cân bằng rơi vật phẩm.
- Bảo vệ độ bền vũ khí và lọc Mending. Thêm cấu hình JSON cho máy chủ.
- Thêm mẫu lâu đài xác sống, đồn trú và chiếm đóng điểm kiểm soát.
- Thêm hướng dẫn chuyển thế giới hiện có bằng bản sao thử nghiệm và kiểm tra việc chuyển vật phẩm, hồ sơ, giao dịch và lãnh thổ.

Xem [báo cáo kiểm thử](TEST_REPORT.md) để biết phạm vi xác nhận cho Minecraft 26.3.

## 1.0.0 cho Youer 26.3 (lịch sử)

- Chuyển lớp tích hợp server sang NeoForge 26.3.0.102 và nhắm tới Youer 26.3, dùng JDK 25.
- Dùng Gradle Wrapper 9.8.1 và ModDevGradle 2.0.148. Thêm `build.bat` cho Windows và tên JAR riêng cho đích NeoForge.
- Thêm phát triển dân số trong khu định cư với dân làng thật, giường trống, lương thực, an toàn và liên kết gia đình.
- Thêm huy hiệu tùy chọn cho Java 26.3.
- Giữ lệnh chat và thực thể Vanilla cho mod cơ sở.
- Đưa bản phát hành 26.2 về lịch sử Git để tránh cài nhầm.
- Thêm cấu hình GameTest riêng cho lệnh vương quốc và trang bị Zombie.

## 1.0.0 cho Forge 26.2 (lịch sử)

- Khởi tạo dự án Gradle Wrapper với đích Minecraft Java 26.2 và Forge 65.1.5.
- Thêm mô hình miền cho vương quốc, thành viên, kho tài nguyên, lãnh thổ và quan hệ chiến tranh.
- Thêm hồ sơ NPC, phân vai và mô hình huấn luyện theo thời gian.
- Thêm lệnh quản lý kho và vùng đất, ra lệnh cho lính gác hoặc bộ binh, đánh chiếm theo thời gian và đình chiến hai chiều.
- Thêm hai bản thiết kế, nhiệm vụ thu hoạch lúa mì và lựa chọn trang bị cho zombie thường.
- Dùng `EntityTypes.ZOMBIE` cho registry của Minecraft 26.2. Thêm metadata pack cho Minecraft 26.2. Xác nhận Gradle build JAR Forge và hai bài kiểm tra trên GameTest Server.
- Tài liệu hóa quy trình cài Windows và Dedicated Server.
