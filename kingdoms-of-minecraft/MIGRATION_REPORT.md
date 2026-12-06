# Báo cáo nâng cấp dữ liệu

## Fabric 2.29.0

Định dạng công trình phiên bản 7 bổ sung dấu hiệu công trình được đặt dưới địa tầng khi khảo sát. Bộ đọc tiếp tục nhận phiên bản 1–6. Các công trình đã có sử dụng phạm vi tầng ngầm của bản thiết kế. Máy chủ giữ vật liệu đã thanh toán, tiến độ, UUID thợ và cấu trúc đã xây. Dữ liệu lưu giữ trạng thái tạm dừng, lý do và mục tiêu thoát hiểm. Sau khi nạp lại, thợ chọn đường từ vị trí và địa hình thực tế.

Tệp cấu hình cũ tự dùng giá trị mặc định cho các khóa `undergroundTerrain` còn thiếu. [Cấu hình khảo sát công trình ngầm](INSTALL.md)

## Fabric 2.28.0

Máy chủ đọc định dạng công trình phiên bản 6 và tiếp tục từ số bước, vật liệu đã thanh toán và tọa độ giàn đã lưu. Hàng đợi đào của công trình cũ được đối chiếu lại với trạng thái khối hiện tại, nên các ô nước đã được ghi vào hàng đợi trước đây có thể được bỏ qua. Giàn cũ được đọc với trạng thái khô mặc định. Giàn mới đặt trong nước nguồn lưu thuộc tính ngập nước của khối và trả lại nguồn khi tháo dỡ.

## Fabric 2.27.0

Định dạng công trình phiên bản 6 đọc dữ liệu phiên bản 1–5. Dữ liệu mới ghi tọa độ khối cứu hộ tạm, UUID của thợ đang tự cứu và mốc thoát an toàn. Sau khi máy chủ mở lại thế giới, thợ tìm đường từ vị trí thực tế và các khối hỗ trợ đã tồn tại. Tiến độ bản thiết kế, phân công và vật liệu đã thanh toán tiếp tục dùng dữ liệu đã lưu. Dùng bản sao lưu trước khi nâng cấp nếu cần mở thế giới bằng phiên bản trước.

## Fabric 2.26.0

Tệp công trình phiên bản 5 đọc được các bản lưu từ phiên bản 1 đến 4. Với công trình cũ có nhiều thợ đã phân công, máy chủ giữ một thợ theo thứ tự trong bản lưu. Những thợ còn đứng trên giàn được chuyển sang nhiệm vụ xuống giàn trước khi nhận công trình khác. Tọa độ giàn, tiến độ và vật liệu đã thanh toán tiếp tục được lưu. Để mở lại bằng 2.25.0, dùng bản sao thế giới được lưu trước khi chạy 2.26.0.

Khi mở thế giới hoặc sáp nhập vương quốc, máy chủ ưu tiên giữ thợ đang được phân công rồi dùng thứ tự UUID để giữ tối đa hai thợ. Thợ vượt giới hạn trở về nghề dân thường và có thể chọn nghề khác. Cư dân giữ UUID, quan hệ gia đình và chỗ ở. Chunk tải muộn sẽ đồng bộ nghề mới vào chính thực thể cũ.

## Fabric 2.24.0

Tệp công trình phiên bản 4 lưu tọa độ giàn giáo tạm, mục tiêu tiếp cận và trạng thái tháo dỡ cùng tiến độ thi công. Bộ đọc tiếp tục nhận phiên bản 1 đến 3. Khi mở lại thế giới, thợ tìm đường từ vị trí hiện tại trên các khối giàn còn tồn tại và dùng khoản vật liệu đã dành riêng cho công trình.

## Lên 2.23.0

Công trình giữ tọa độ, hướng, các bước đã đặt và vật liệu còn dành riêng. Khi mở lại thế giới, máy chủ khôi phục phân công của công trình đang chạy trước khi nhận dự án mới. Giai đoạn hiển thị được xác định lại theo thợ xây và công việc có thể thực hiện.

## Lên 2.22.0

Kho và công trình tiếp tục đọc định dạng đã lưu. Tọa độ, tiến độ, hướng và danh sách vật phẩm dành riêng giữ nguyên. Khi thi công hoặc hoàn trả, chương trình dùng nhóm để tính số lượng nhưng vẫn ghi nhận từng vật phẩm thực tế trong phần dành riêng.

## Lên 2.21.0

Công trình đã lưu tiếp tục dùng tọa độ gốc, hướng, tiến độ và vật liệu dành riêng. Hướng mặt tiền tự động áp dụng khi chọn vị trí mới. Các mẫu có lối vào lệch khỏi điểm gốc dùng thông tin mặt tiền riêng, giữ nguyên hình khối và bố cục công trình.

## Lên 2.20.0

Dữ liệu kho chung và công trình được lưu trong cùng bản ghi SavedData. Thế giới cũ nhập dữ liệu từ `kingdomsofmc/blueprints.dat` khi kho chưa có dữ liệu công trình. Tiến độ, vật liệu đã giữ riêng và công trình đang xây được đọc lại theo định dạng cũ. Quy tắc trả trước áp dụng cho đơn xây mới.

Kho có tám trang, tổng cộng 360 ô, để chứa đủ nguyên liệu cho mẫu lâu đài trang trí cần tới 346 ô. Chỉ số ô mới dùng số nguyên. Chỉ số ô cũ được chuyển từ định dạng byte và vật phẩm giữ nguyên ô.

Khi hủy đơn đã trả trước, số vật liệu chưa dùng trở lại kho chung. Nếu kho đầy, phần chưa trả vẫn được lưu trong công trình để có thể nhận lại sau khi dọn chỗ.

Kiểm thử JAR phát hành trên bản sao dữ liệu 2.19.1 giữ đúng 63 bánh mì tại ô 213 và nhập đủ bốn công trình. Tệp `blueprints.dat` cũ khớp từng byte sau khi máy chủ lưu và dừng bình thường.

## Lên 2.19.1

Liên kết Dây Xích đã lưu tiếp tục đọc UUID người giữ và dữ liệu vật phẩm hoàn trả. Máy chủ chuyển sang kiểm tra lãnh thổ của dân làng khi chiêu mộ. Dữ liệu đăng ký doanh trại cũ và dấu nguồn Village được bỏ qua. [Hướng dẫn chiêu mộ](README.md#dân-cư-nghề-và-quân-đội)

## Lên 2.19.0

Vương quốc chưa có dữ liệu cấp bắt đầu ở cấp 1. Cấp và vật phẩm kho chung lưu theo UUID vương quốc bằng SavedData trong Overworld. Số dư tài nguyên dạng đếm cũ vẫn phục vụ các hệ thống lịch sử như gia đình và sửa Golem. Kho chung lưu đồ Minecraft thật và được nạp qua giao diện.

Nghề đã chọn, trang bị và hồ sơ NPC hiện có được đọc lại. Lệnh quân đội cũ được đọc theo định dạng đã lưu và chuyển về các nhiệm vụ tương thích. Hiệp ước và đề nghị ngoại giao cũ không còn tác dụng. Công trình cũ và số vật liệu dành riêng cho bản thiết kế đang thi công vẫn đọc được. Dự án nhà nhỏ hoặc tháp canh theo lệnh thời kỳ trước còn mục hủy trong **Xây dựng**.

Dây Xích đang dùng giữ liên kết. Hồ sơ dây đặt trước bản này thiếu dấu xác nhận đưa dân làng từ Village. Để dùng họ cho lượt chiêu mộ mới, nối Dây Xích tại Village rồi đưa họ đến doanh trại. [Hướng dẫn người chơi](README.md#dân-cư-nghề-và-quân-đội)

## Lên 2.18.0

Tệp `kingdomsofmc/founding_terrain.dat` ghi phiên bản của lượt san nền mới, cột đã hoàn thành và độ cao đang xử lý. Hai góc đã chọn tiếp tục lưu cùng người chơi. Khi người chọn quay lại cùng chiều không gian và chunk cần thiết được tải, máy chủ tiếp tục từ vị trí đã lưu.

Lượt san nền đã hoàn thành ở bản cũ vẫn cho phép xác nhận thành lập. Lượt cũ còn dang dở chờ thao tác trực tiếp trong Que Chỉ Huy trước khi áp dụng quy tắc san mới. Việc nâng cấp hoặc mở menu tự nó không bắt đầu lượt san cũ. Dữ liệu theo dõi block đã đặt ở bản trước vẫn đọc được.

## Lên 2.17.0

Dữ liệu sở hữu, tường và cổng tiếp tục dùng các hồ sơ đã lưu. Tương tác block và sát thương đi qua quy tắc Minecraft cùng kiểm tra đồng minh. Khóa `borderProtection.protectAssets` cũ được bỏ qua.

Rương đã mở giữ nguyên vật phẩm đang có. Rương tự sinh chưa mở tiếp tục dùng mã bảng loot đã lưu và nhận phần thưởng mới ở lần sinh vật phẩm đầu tiên. Công trình dựng qua Que Chỉ Huy giữ quy tắc rương trống của công trình người chơi.

Bản ghi khu định cư có thể chứa người thắng đang chờ tiếp quản nếu vương quốc của họ đã hết sức chứa. Máy chủ lưu quyền của người thắng ngay sau khi vua chết và tự thử lại khi có chỗ. Dữ liệu cũ đọc trường này với danh sách trống.

## Lên 2.16.0

`kingdomsofmc/realm_gates.dat` lưu theo schema 3. Dữ liệu cổng đang hoạt động giữ UUID, khung, lính gác, chế độ và nấc nâng. Trường HP cũ được bỏ khi ghi lại. Bản ghi cổng đã mất cánh được giữ ở trạng thái ngừng vận hành để máy chủ nhận ra vị trí và tránh sinh lại cổng.

Đã chạy đúng JAR phát hành trên bản sao thế giới 2.12.0. Máy chủ ghi lại đủ bốn cổng từ schema 2 lên schema 3 và xác nhận cả bốn vẫn tự đóng mở. Mã băm tệp dữ liệu và tệp cổng của thế giới gốc giữ nguyên. [Nhật ký nâng cấp](docs/test-reports/2.16.0/legacy-gates.txt)

Máy chủ lưu tiến độ san nền để tiếp tục cùng lựa chọn sau khi khởi động lại. Với cặp góc đã lưu từ trước, người chơi chủ động xác nhận trong Que Chỉ Huy để yêu cầu kiểm tra và chuẩn bị nền. Nâng cấp JAR không tự kích hoạt san nền trên những cặp góc cũ.

Khi chuyển quyền sau trận đánh vua, các thửa đất tiếp tục dùng cùng UUID và tọa độ. Công trình, rương và vật phẩm bên trong vẫn nằm ở vị trí lưu cũ. Kho tài nguyên của vương quốc được chuyển một lần. Nếu vượt giới hạn lưu trữ của vương quốc bên thắng, lần đánh kết liễu bị chặn để giữ nguyên quyền sở hữu và dữ liệu hiện có.

## Từ 2.13.0 lên 2.14.0

Golem thuộc vương quốc nhận dạng Warden trên chính thực thể Minecraft đã lưu. UUID, nhiệm vụ, liên kết lò rèn, lượt hồi kỹ năng và tỷ lệ máu hiện tại được giữ. Máy chủ suy ra dạng Warden từ sở hữu hoặc đăng ký thực tế. Iron Golem chưa đăng ký từng nhận đủ bộ chỉ số nâng cấp của mod cũ được khôi phục chỉ số Vanilla theo cùng tỷ lệ máu.

Vật phẩm cũ `kingdomsofmc:iron_chain` được đọc thành `kingdomsofmc:chain_rope`. Túi đồ, rương và vật phẩm đã giữ trong liên kết dùng lại cùng dữ liệu vật phẩm. Bản lưu giữ UUID người dẫn và NPC qua lần nâng cấp.

## Từ 2.12.0 lên 2.13.0

Hai góc khảo sát mới được lưu trong dữ liệu người chơi. Nghề được chọn và trang phục đồng bộ được lưu trên chính dân làng. Cư dân từ bản trước vẫn dùng hồ sơ nghề, vị trí làm việc và giường hiện có. Dự án xây dựng giữ định dạng, kho và mã Blueprint đã lưu.

Đã mở bản sao thế giới 2.12.0 với JAR 2.13.0. Cả 14 dân làng trước đây đứng gần giường mà chưa ngủ đã nằm ngủ ở lần chạy lại. Tọa độ nhà và UUID của họ giữ nguyên. [Đối chiếu sau khi khởi động lại](docs/test-reports/2.13.0/PAIRED_BED_RESTART.md)

## Từ 2.11.1 lên 2.12.0

Kingdom dùng bộ cấu trúc `kingdomsofmc:kingdoms` khi sinh vùng mới. Minecraft tiếp tục đọc các mảnh `kingdomsofmc:medieval_city_section` đã lưu dưới khóa làng cũ. Bản sao thế giới seed 42 đã mở và lưu thành 128 × 128 cũ. Mảnh cấu trúc và tám vị trí block đối chiếu giữ nguyên. [Đối chiếu thế giới cũ](docs/test-reports/2.12.0/legacy-world.txt)

Cấu hình cũ `replaceVanillaVillages` vẫn đọc được để xác định có sinh vương quốc mới hay không. Dữ liệu cổng cũ tiếp tục giữ vị trí, HP và trạng thái phá hủy. Các cổng rào tự sinh ở trạng thái đóng mặc định trong định dạng cũ dùng chế độ tự động sau khi nâng cấp.

Lệnh quân đội mới lưu trong dữ liệu thế giới. Dây Xích Sắt lưu cùng thực thể dân làng. Giường, điểm làm việc và vai trò hiện có vẫn được lấy từ hồ sơ hoặc thực thể đã lưu.

## Từ 2.10.0 lên 2.11.0

Công trình mới dùng tệp `world/kingdomsofmc/blueprints.dat` để lưu mã mẫu, vị trí, hướng, kho vật liệu, đội thợ và tiến độ. Dữ liệu dự án nhà nhỏ và tháp canh cũ tiếp tục được đọc từ `work.dat`. Bản lưu thiếu tệp bản thiết kế bắt đầu với danh sách công trình mới trống.

## Từ 2.9.0 lên 2.10.0

Dữ liệu thành có thêm danh sách `civilian_homes` gồm UUID cư dân, vương quốc, dimension, lối vào và đầu giường. Bản lưu cũ thiếu trường này sẽ chọn từ các giường hiện có khi cư dân và các chunk liên quan được tải. Trạm nghề và lệnh đã giao tiếp tục đọc từ dữ liệu của dân làng và hồ sơ nhiệm vụ.

Đã mở và lưu bản sao thế giới 2.9.0 bằng JAR 2.10.0 trên Fabric Dedicated Server. 115 UUID đã lưu của cư dân, lính và Iron Golem, chín rương, 30.294 trạng thái khối và `HouseVersion=2` đều khớp khi đối chiếu. [Kết quả nâng cấp](docs/test-reports/2.10.0/legacy-2.9.0.txt)

## Từ 2.8.0 lên 2.9.0

Thành sinh mới ghi `HouseVersion=2` để dùng cách chọn lô nhà và công trình nghề mới. Các phần thành đã sinh hoặc đã có bản ghi công trình tiếp tục dùng phiên bản đã lưu khi người chơi mở rộng vùng khám phá. Phiên bản 1 vẫn đọc vị trí nhà và nghề của 2.8.0. Mọi vật phẩm trong các rương đã có tiếp tục nằm trong dữ liệu chunk của Minecraft.

Đã mở và lưu bản sao thế giới 2.8.0 bằng JAR 2.9.0 trên Fabric Dedicated Server. Với random tick tắt, 30.294 trạng thái khối, chín rương và phiên bản bố cục đã lưu đều khớp trước và sau nâng cấp. Lượt đầu có random tick ghi nhận năm khối cỏ trở thành đất. [Kết quả đối chiếu](docs/test-reports/2.9.0/legacy-2.8.0.txt)

## Từ 2.7.0 lên 2.8.0

Các phần công trình của thành sinh mới ghi `HouseVersion=1` để những chunk thuộc cùng thành dùng chung mẫu nhà. Phần công trình từ 2.7.0 thiếu trường này tiếp tục dựng nhà theo mẫu cũ, kể cả khi người chơi chỉ mới khám phá một phần thành. Khi mở lại thế giới, Minecraft đọc các khối, rương và vật phẩm đã có trong chunk như trước.

Những khu dân cư mới lưu phiên bản nhà cùng hồ sơ định cư để dân làng tới đúng lối vào. Dữ liệu cũ đọc với mặc định phiên bản 0.

Đã mở và lưu một bản sao thế giới 2.7.0 trên Fabric Dedicated 26.3 bằng JAR 2.8.0. Cả 16 rương nhà dân và 15.840 trạng thái khối đối chiếu đều khớp bản sao trước nâng cấp. [Kết quả đối chiếu](docs/test-reports/2.8.0/legacy-housing.txt)

## Từ 2.6.0 lên 2.7.0

Các cổng thành đã có tiếp tục đọc bằng vị trí, kiểu cổng, HP, quyền và đội gác đã lưu. Các mảnh thành 2.6.0 thiếu trường `GatehouseVersion` dùng thiết kế cũ, kể cả khi phần công trình còn lại nằm ở chunk chưa sinh. Thành bắt đầu sinh từ 2.7.0 lưu phiên bản cổng mới và đăng ký Cánh Cổng Lớn. Dữ liệu cổng mới ghi thêm loại cánh, độ cao hiện tại và đích chuyển động để tiếp tục đúng trạng thái sau khi mở lại thế giới.

Que Chỉ Huy đã có dùng cùng mã vật phẩm. Khi người chơi chết, phần dữ liệu giữ que được lưu cùng nhân vật nếu que chưa thể trả về túi đồ. Sao lưu cả thư mục thế giới và dữ liệu người chơi trước khi cập nhật, nhất là khi cần quay về 2.6.0.

Trong bản kiểm thử riêng phần cổng 2.7.0, một bản sao thành 2.6.0 giữ nguyên cổng gỗ, 500 HP và UUID của cả tám lính gác sau hai lần mở và lưu. Một cổng lớn được lưu giữa lúc nâng ở hàng 3, sau đó giữ đúng UUID và 500 HP rồi tự nâng tiếp đến hàng 7 khi máy chủ khởi động lại. [Cổng cũ](docs/test-reports/2.7.0/legacy-gate.txt) · [Chuyển động sau khởi động lại](docs/test-reports/2.7.0/large-gate-restart.txt)

## Từ 2.5.1 lên 2.6.0

Các thành sinh mới dùng bề rộng 128 block theo mặc định và cung điện phiên bản 4. Vị trí, kích thước, thiết kế và dữ liệu của thành đã lưu tiếp tục dùng định dạng cũ. Cấu hình 2.5.1 có cả ba hồ sơ rộng 256 block nhận mặc định 128 cho lần sinh mới. Hồ sơ với bề rộng tùy chỉnh vẫn đọc được.

Khi Zombie hoặc Skeleton cũ được tải, mod dọn các món khớp với bộ trang bị đã cấp trong các bản trước. Trang bị có nguồn gốc không phân biệt được như đinh ba vốn có của Drowned được giữ lại. Sao lưu thế giới và cấu hình trước khi cập nhật.

Đã mở, kiểm tra và lưu lại một bản sao thành 2.5.1 bằng đúng JAR 2.6.0. Thành rộng 256 block, 49 UUID đã ghi, 11 điểm khối, bốn bản ghi thiết kế lâu đài và trạng thái cổng đều khớp sau cập nhật. Phép thử riêng đã tải dữ liệu thực của bốn xác sống 2.5.1 để kiểm tra trang bị Vanilla và mũ đã được người chơi đặt tên. [Bản sao thành cũ](docs/test-reports/2.6.0/legacy-city.txt) · [Dữ liệu xác sống cũ](docs/test-reports/2.6.0/legacy-undead.txt)

## Từ 2.5.0 lên 2.5.1

Cung điện bắt đầu sinh trong bản này dùng `CastleVersion=3`. Hai phiên bản thiết kế đã lưu tiếp tục được dùng để hoàn thiện phần công trình còn nằm ở chunk chưa sinh. UUID vua, chốt hoàng gia và dữ liệu rương dùng cùng định dạng.

Lính tuần tra tự sinh của thành hiện đại dùng lại UUID và chốt đã lưu để nhận tuyến nội thành hoặc tuyến trên tường. Tuyến dài được tính khi chơi. Chốt chỉ huy do người chơi đặt vẫn được đọc theo cấu hình đã lưu.

Một bản sao thế giới đã lưu bằng 2.5.0 mở và lưu lại được trên Dedicated Server 2.5.1. Cả 20 UUID lính tường và 20 UUID lính nội thành cùng chốt đã lưu đều khớp. Hai lính được theo dõi đã đi qua giới hạn tuyến cũ. Các điểm đối chiếu của lâu đài, rương kho báu và dữ liệu người chơi vẫn khớp. [Kiểm tra nâng cấp bằng JAR bàn giao](docs/test-reports/2.5.1/legacy-patrol-upgrade.txt)

## Từ 2.4.0 lên 2.5.0

Thiết kế lâu đài hai tầng nổi và một tầng hầm áp dụng cho những thành bắt đầu sinh từ 2.5.0. Các cấu trúc đã lưu từ 2.4.0 tiếp tục dùng bản thiết kế cũ ngay cả khi một phần của chúng còn nằm trong chunk chưa sinh. Rương và nội dung đã lưu vẫn dùng dữ liệu container của Minecraft.

Cổng đã đăng ký trước đây đọc được và nhận 500 HP mặc định. Các đoạn cổng tiếp tục dùng dữ liệu vị trí, quyền và lính gác đã lưu. Khi tải các vị trí canh cũ phía ngoài, mod chuyển đúng các lính gác đó vào phía trong khi điểm mới khả dụng, giữ UUID và nhiệm vụ. Sao lưu toàn bộ thế giới trước khi thay JAR trên client và server.

Đã mở và khởi động lại bản sao thành Đồng bằng 2.4.0 bằng đúng JAR bàn giao. Hai lượt giữ nguyên 133 UUID thực thể đã lưu, tệp người chơi, tài nguyên, chủ quyền, tám rương kho báu và các điểm đối chiếu của lâu đài cũ. Cổng cũ đọc được 500/500 HP và cả hai lính gác chuyển vào trong vẫn có UUID và chốt đã lưu sau lần mở lại. [Biên bản nâng cấp trên Fabric Dedicated Server](docs/test-reports/2.5.0/legacy-2.4-upgrade.md)

## Từ 2.3.0 lên 2.4.0

Sao lưu thư mục save và cấu hình trước khi thay JAR. Kiểu thành mới dùng dữ liệu phiên bản 2 khi tạo công trình trong chunk mới. Phần công trình 2.3.0 đã lưu tiếp tục đọc kích thước, vị trí, vật liệu và sơ đồ cũ. Tệp JSON từ 2.3.0 vẫn đọc được. Các chiều rộng mặc định cũ được chuyển thành mặc định 256 block cho thành mới. Chiều rộng thành mới có thể đặt là 224, 256 hoặc 288 block.

Mỗi đội hình tự sinh mới có khóa vị trí ổn định cho vua, dân cư, các nhóm lính và Iron Golem. Số lượng đội hình được lưu khi thành hình thành, để mỗi chunk có thể kích hoạt NPC của mình khi được mô phỏng. Nội dung kho báu, kho nghề và kho quân nhu lưu bằng container Minecraft, giống các vật phẩm đã cất từ trước.

Đã mở bản sao save 2.3.0 hai lần bằng JAR 2.4.0 bàn giao. Cả hai tiến trình lưu và thoát mã 0. Phép đối chiếu giữ nguyên lãnh thổ Taiga 512 × 512, chủ sở hữu, 36 hồ sơ NPC, 35 UUID dân làng đã lưu, ba marker, sáu vị trí công trình và 61 bản ghi rương chưa mở. Tệp người chơi chứa Que Chỉ Huy khớp từng byte. [Biên bản chạy Minecraft](docs/test-reports/2.4.0/legacy-upgrade.md)

[Cài đặt và cấu hình](INSTALL.md) · [Báo cáo kiểm thử](TEST_REPORT.md)

## Từ 2.2.0 lên 2.3.0

1. Dừng máy chủ hoặc thoát Singleplayer rồi sao lưu toàn bộ save và cấu hình. Thử bằng bản sao trước khi nâng cấp save đang chơi.
2. Thay JAR trên cả hai phía. Giữ thư mục `kingdomsofmc` bên trong save. Các bản ghi vương quốc, chunk, khu chữ nhật, thành viên, huy hiệu, cấp bậc, dân cư, nghề và gia đình vẫn được đọc ở định dạng tương thích.
3. `kingdomsofmc/territory.dat` đọc schema 1 và các bản ghi giấy phép cũ. Bản sao nguyên byte `territory.dat.pre-access.bak` được lưu trước khi ghi schema 2, chứa quyền ra vào và đề xuất mới. Giấy phép nhập cảnh cũ nhận diện trực tiếp người đã được cấp trong vùng và đến khi hết hạn. Các quyền tài sản trong giấy cũ vẫn có phạm vi riêng.
4. Công tắc cấu hình chặn qua biên giới cũ được bỏ qua. Qua biên giới dựa vào va chạm thật. Khi cấp và thu hồi quyền, lính canh đổi nhận diện ở lượt AI tiếp theo.
5. Thành cũ, lãnh thổ và hình dạng công trình giữ nguyên. Chỉ chunk mới sinh thành phố theo hồ sơ mới. Người chơi có thể đăng ký thêm đoạn tường hoặc mở rộng đất qua giao diện. Các dữ liệu cổng, phòng thủ vật lý và điểm chỉ huy được lưu ở dữ liệu Overworld.
6. Nếu phải quay lại 2.2.0, khôi phục toàn bộ bản sao trước nâng cấp cùng phiên bản JAR, thay vì trộn file của hai lần lưu.

Đúng JAR phát hành đạt 1/1 ca lúc nâng cấp bản sao thế giới lưu từ 2.2.0 và 1/1 ca khi tiến trình Fabric mới mở lại. Giữ UUID của hai vương quốc, gồm vùng thủ đô chữ nhật X/Z 40–47 và 40–46, không giới hạn độ cao. Xác nhận quyền trên chunk cũ, kho, tám UUID cư dân, Wanderer giữ huy hiệu Đồng và lệnh đi theo, cùng huy hiệu Kim cương cấp lại và quyền quân sự của thành viên thử. Bản sao trước chuyển đổi khớp từng byte. [XML nâng cấp](docs/test-reports/2.3.0/migration.xml) · [XML mở lại](docs/test-reports/2.3.0/migration-restart.xml)

[Báo cáo kiểm thử 2.3.0](TEST_REPORT.md)

## Lịch sử 2.1.0 lên 2.2.0

## Thế giới và file lưu

- Dừng hẳn máy chủ, sao lưu toàn bộ thư mục thế giới cùng file cấu hình, rồi thay JAR và khởi động lần đầu trên bản sao.
- Thư mục `kingdomsofmc` bên trong thế giới tiếp tục dùng `realms.dat`, `citizens.dat` và `work.dat`. Lãnh thổ cũ vẫn nhận diện theo chunk và dimension. Vùng chữ nhật mới, cổng, huy hiệu, quyền được giao và giấy phép có dữ liệu riêng. Vương quốc, công trình và thực thể giữ UUID hiện có.
- Lần mở đầu tiên, mod lưu các file dữ liệu cũ hiện diện thành `kingdomsofmc/*.pre-territory.bak`. File `territory.dat` có phiên bản schema và checksum. Khi thay thế một bản hợp lệ, hệ thống tạo `territory.dat.bak`. Cổng có file lưu riêng. Các file riêng này không thay cho bản sao lưu cả thế giới.
- Huy hiệu kế thừa lấy từ vị trí đang giữ. Chủ vương quốc và vua NPC có Ruby, tướng có Diamond, chỉ huy có Emerald, đội trưởng có Gold, binh lính có Silver và cư dân có Copper. Huy hiệu hiển thị do server đồng bộ từ dữ liệu hiện có, nên quá trình nâng cấp không sinh thêm NPC.
- Khi mở bản 2.2.0 lần đầu, các vương quốc mới hoặc căn cứ mới có thể dùng góc chính xác. Các quyền mới gắn với UUID cũ nên không phụ thuộc Que Chỉ Huy. Một số thao tác chỉnh hình chữ nhật chỉ áp dụng cho vùng chữ nhật tạo ở 2.2.0.
- Nếu cần quay lại 2.1.0 sau khi đã chơi trên 2.2.0, khôi phục toàn bộ bản sao trước nâng cấp cùng JAR trước đó. Tránh trộn các file dữ liệu từ nhiều thời điểm. Hãy giữ bản lỗi để có thể chẩn đoán nếu checksum, schema hoặc tham chiếu UUID báo lỗi.

## Kết quả trên JAR bàn giao

Hai tiến trình Fabric độc lập dùng đúng SHA-256 của JAR 2.2.0 đạt 2/2 ca khi nâng cấp và 2/2 ca sau khi mở lại. Trên bản sao thế giới 2.1.0, bộ thử tìm lại đúng vương quốc, kho tài nguyên, quyền trên chunk cũ và tám UUID cư dân. Bản sao `*.pre-territory.bak` khớp từng byte với file trước nâng cấp. Vua có Ruby, cư dân có Copper. [Lượt nâng cấp](docs/test-reports/2.2.0/migration.xml)

Sau khi khởi động tiến trình mới, Wanderer vừa chiêu mộ còn đúng UUID, kỹ năng, Copper và lệnh đi theo. Thành viên thử nghiệm giữ Diamond, bổ nhiệm quân sự và quyền được giao. ID huy hiệu đã thu hồi tiếp tục bị từ chối và ID cấp lại vẫn hợp lệ. [Lượt mở lại](docs/test-reports/2.2.0/migration-restart.xml)
