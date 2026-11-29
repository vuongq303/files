# Báo cáo nâng cấp dữ liệu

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
