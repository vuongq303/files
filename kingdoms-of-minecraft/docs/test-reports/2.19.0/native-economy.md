# Thử nâng cấp vương quốc và kho chung trên Fabric

Các phiên bên dưới chạy Minecraft Java 26.3, Fabric API 0.167.0+26.3 và Temurin 25. Client đồ họa dùng Loader 0.20.0, kết nối localhost vào Dedicated Server Loader 0.20.1. Cả hai dùng cùng JAR trong mỗi phiên. Thế giới thử là bản sao seed 42 có vương quốc TerrainQA đã thành lập ở 2.18.0.

## Lượt xác minh JAR phát hành

JAR mang SHA-256 `d44982e6b0bbd017f0d5781a0d02c8376914f5fb9f0f27c27892bbd35b15312e` mở lại bản sao đã nâng cấp ở lượt tích hợp. Que Chỉ Huy hiển thị vương quốc cấp 2. Máy chủ xác nhận người chơi giữ 13 cấp kinh nghiệm và 23 điểm lẻ. Người chơi dùng kho trong Client để gửi và rút lại chiếc cúp đã lưu. Đọc dữ liệu trên đĩa sau mỗi lần chuyển xác nhận đúng một chiếc cúp với tên riêng, Efficiency IV và độ mòn 37. Cả hai tiến trình thoát mã 0. Các lớp kho, cấp độ và giao diện quản lý trong hai gói khớp từng byte. [Ảnh kho trên JAR phát hành](native-economy-release.png) · [Nhật ký và đối chiếu dữ liệu](native-economy-evidence.txt)

## Lượt xác minh tích hợp trước bản JAR cuối

Dùng ứng viên 2.19.0 có SHA-256 `6d63ca034f9d26cf6169d9ab2ab5926cedf1bc761f09206f96d082189f057ce9` trên bản sao mới. Client Sinh tồn mở Que Chỉ Huy, đọc chi phí rồi nâng vương quốc từ cấp 1 lên cấp 2 bằng đúng 45 XP. Máy chủ đọc 13 cấp và 23 điểm sau khi trừ từ 15 cấp và 0 điểm, tương ứng từ 315 xuống 270 XP. Cả hai bản ghi SavedData sau gửi và rút đồ đều ghi cấp vương quốc là 2. [Màn hình chi phí nâng cấp](native-economy-level.png)

Người chơi mở Kho chung trong mục Tài nguyên, chuyển chiếc cúp kim cương Efficiency IV có tên riêng vào bằng Shift-click rồi chuyển trang và quay lại trang đầu. Shift-click lần nữa đưa cúp về túi đồ. Đối chiếu dữ liệu đã lưu sau từng lượt xác nhận luôn chỉ có một chiếc, với độ mòn 37, tên và Efficiency IV giữ nguyên. Dedicated và Client đều thoát mã 0. Lượt chạy này đọc dữ liệu lưu trên đĩa ngay sau khi chuyển đồ. Lượt ứng viên bên dưới kiểm tra thêm thao tác sau khi khởi động lại. [Ảnh gửi đồ](native-economy-stored.png) · [Ảnh rút đồ](native-economy-withdrawn.png) · [Đối chiếu máy chủ và NBT](native-economy-evidence.txt)

Sau vòng chuyển đồ, máy chủ chạy ở 20 TPS mục tiêu. Lần đọc 100 tick ghi trung bình 4,7 MSPT, P50 1,4 ms, P95 24,8 ms và P99 88,3 ms. Một khung F3 ghi 17 FPS trên Client phần mềm sau khi đóng menu. Bảng bên dưới ghi các khung ở trong menu. [Khung F3](native-economy-metrics.png)

## Lượt xác minh ứng viên

Lượt này dùng ứng viên 2.19.0 có SHA-256 `91b4b6b046090d6420a64f355a85e819530e58ce89a1e10fe573a1bca6b1aea6`. Người chơi thực hiện nâng cấp, mở kho và chuyển vật phẩm trong Client Sinh tồn. Console chuẩn bị điểm kinh nghiệm, vật phẩm đối chứng và đọc dữ liệu thử.

- Que Chỉ Huy hiển thị vương quốc cấp 1, số dư 315 XP và phí 45 XP. Nút nâng cấp chuyển vương quốc lên cấp 2. Máy chủ xác nhận kinh nghiệm của người chơi đổi từ cấp 15 và 0 điểm thành cấp 13 và 23 điểm, giảm đúng 45 XP.
- Mục Tài nguyên mở kho có năm trang và hiển thị túi đồ. Shift-click chuyển chiếc cúp kim cương Efficiency IV có tên riêng và độ mòn 37 vào kho. Đọc dữ liệu lưu xác nhận kho có đúng một chiếc và túi đồ đã trống ở vị trí tương ứng.
- Sau khi khởi động lại Client và Dedicated, Que Chỉ Huy hiện đúng cấp 2. Kho vẫn hiển thị cúp kim cương, tên và enchantment. Shift-click trả lại đúng một cúp cùng toàn bộ dữ liệu đã lưu. Đọc lại tệp kho và người chơi xác nhận kho đã rỗng và túi đồ có chiếc cúp. Hai cặp tiến trình đều thoát mã 0.

## Quan sát hiệu năng ngắn

Cùng bản sao thế giới và góc nhìn, hai phiên đều dùng Client 1.024 × 768 với bộ dựng hình phần mềm llvmpipe. Lấy số liệu bằng `/tick query` và khung hình F3 sau khi tải Client và mở nhóm Vương quốc.

| Phiên thử | TPS mục tiêu | MSPT trung bình | P50 / P95 / P99 | FPS tại khung lấy mẫu |
| --- | --- | --- | --- | --- |
| 2.18.0 đối chứng | 20 | 4,8 | 2,9 / 13,0 / 38,2 ms | 11 |
| Ứng viên 2.19.0 | 20 | 3,4 | 1,0 / 18,3 / 62,8 ms | 7 |

Mỗi lần truy vấn dùng 100 tick. Máy chủ ứng viên dùng khoảng 265 MiB heap khi lấy mẫu sau khi vào thế giới và 246 MiB cuối lượt đầu. Heap Client tương ứng khoảng 303 MiB và 429 MiB. Các lượt chạy ngắn trên máy chia sẻ có nhiều tiến trình thử song song. Số đo này chỉ mô tả lượt thử giao diện, chưa đủ để kết luận về tải đông NPC, thay đổi FPS hoặc rò rỉ bộ nhớ dài hạn.
