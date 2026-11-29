# Báo cáo nâng cấp dữ liệu từ 2.1.0 lên 2.2.0

## Thế giới và file lưu

- Dừng hẳn máy chủ, sao lưu toàn bộ thư mục thế giới cùng file cấu hình, rồi thay JAR và khởi động lần đầu trên bản sao.
- Thư mục `data/kingdomsofmc` bên trong thế giới tiếp tục dùng `realms.dat`, `citizens.dat` và `work.dat`. Lãnh thổ cũ vẫn nhận diện theo chunk và dimension. Vùng chữ nhật mới, cổng, huy hiệu, quyền được giao và giấy phép có dữ liệu riêng. Vương quốc, công trình và thực thể giữ UUID hiện có.
- Lần mở đầu tiên, mod lưu các file dữ liệu cũ hiện diện thành `kingdomsofmc/*.pre-territory.bak`. File `territory.dat` có phiên bản schema và checksum. Khi thay thế một bản hợp lệ, hệ thống tạo `territory.dat.bak`. Cổng có file lưu riêng. Các file riêng này không thay cho bản sao lưu cả thế giới.
- Huy hiệu kế thừa lấy từ vị trí đang giữ. Chủ vương quốc và vua NPC có Ruby, tướng có Diamond, chỉ huy có Emerald, đội trưởng có Gold, binh lính có Silver và cư dân có Copper. Huy hiệu hiển thị do server đồng bộ từ dữ liệu hiện có, nên quá trình nâng cấp không sinh thêm NPC.
- Khi mở bản 2.2.0 lần đầu, các vương quốc mới hoặc căn cứ mới có thể dùng góc chính xác. Các quyền mới gắn với UUID cũ nên không phụ thuộc Que Chỉ Huy. Một số thao tác chỉnh hình chữ nhật chỉ áp dụng cho vùng chữ nhật tạo ở 2.2.0.
- Nếu cần quay lại 2.1.0 sau khi đã chơi trên 2.2.0, khôi phục toàn bộ bản sao trước nâng cấp cùng JAR trước đó. Tránh trộn các file dữ liệu từ nhiều thời điểm. Hãy giữ bản lỗi để có thể chẩn đoán nếu checksum, schema hoặc tham chiếu UUID báo lỗi.

## Kết quả trên JAR bàn giao

Hai tiến trình Fabric độc lập dùng đúng SHA-256 của JAR 2.2.0 đạt 2/2 ca khi nâng cấp và 2/2 ca sau khi mở lại. Trên bản sao thế giới 2.1.0, bộ thử tìm lại đúng vương quốc, kho tài nguyên, quyền trên chunk cũ và tám UUID cư dân. Bản sao `*.pre-territory.bak` khớp từng byte với file trước nâng cấp. Vua có Ruby, cư dân có Copper. [Lượt nâng cấp](docs/test-reports/2.2.0/migration.xml)

Sau khi khởi động tiến trình mới, Wanderer vừa chiêu mộ còn đúng UUID, kỹ năng, Copper và lệnh đi theo. Thành viên thử nghiệm giữ Diamond, bổ nhiệm quân sự và quyền được giao. ID huy hiệu đã thu hồi tiếp tục bị từ chối và ID cấp lại vẫn hợp lệ. [Lượt mở lại](docs/test-reports/2.2.0/migration-restart.xml)
