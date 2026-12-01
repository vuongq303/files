# Kiểm thử Minecraft Client và Dedicated Server 2.15.0

JAR của hai tiến trình có SHA-256 `d0b8c217fd5a0f2e40d6a526c5e1276c03807c92668b0e475e70e3602df0591c`. Máy chủ Fabric 26.3 báo `Done (1.619s)` và nhận kết nối từ Minecraft Client 26.3 qua localhost. Cả hai tiến trình thoát mã 0. Lượt này dùng bản sao thế giới phẳng, tài khoản thử cục bộ và giao diện `en_us`. Dịch vụ xác thực Mojang báo không kết nối được trong môi trường thử. Đã kiểm tra kết nối chơi cục bộ với `online-mode=false`.

## Trang bị thật

Người có quyền quân đội trong thế giới thử ném từng món bằng phím Q. Bộ binh nhặt kiếm sắt, mũ sắt và khiên. Máy chủ ghi đúng `mainhand`, `head` và `offhand`. Sau khi người chơi ném mũ kim cương, bộ binh đổi đúng ô `head`, giữ kiếm và khiên, đồng thời trả lại đúng một mũ sắt có `count: 1`. Máy khách hiển thị mũ, vũ khí, khiên và huy hiệu cùng lúc. Sau khi khởi động lại Dedicated Server với cùng JAR và bản lưu, cùng UUID vẫn giữ đủ ba món trong đúng ô. Máy chủ báo `Done (0.325s)` và thoát mã 0. [Ảnh lính đã trang bị](native-soldier-gear.png)

## Hộ tống

Tương tác với bộ binh bằng Que Chỉ Huy và bấm hộ tống. Menu hiện nút dừng hộ tống. Sau lệnh, máy chủ sinh một Vindicator 24 máu không tự tấn công để thử phản ứng chủ động. Bộ binh hạ Vindicator và máu người chơi vẫn là 20. Khi người chơi di chuyển tới Z = −4,50, bộ binh tiến về đội hình tại Z = −4,23. Bộ GameTest kiểm tra thêm hủy lệnh, giới hạn đuổi mục tiêu, ưu tiên mối đe dọa và hàng ngũ nhiều lính. [Ảnh menu hộ tống](native-escort-menu.png) · [GameTest độc lập](packaged-gametest.xml)

## Ngoại hình và hoạt ảnh nghề nghiệp

Trong Minecraft Client, cùng NPC đổi từ thợ xây sang thợ mỏ qua danh sách nghề, nhận vị trí khoáng sản bằng Que Chỉ Huy rồi vung cúp. Hai khung hình liên tiếp cho thấy tư thế chuẩn bị và tay vung cúp. Máy chủ xác nhận quặng đã được đào và NPC vẫn có ô trang bị rỗng, xác nhận cúp chỉ dùng để hiển thị. Lượt đồ họa này quan sát trực tiếp thợ mỏ. GameTest bổ sung ca chặt và trồng lại cây, cùng hai pha thả và thu cần câu. [Khung chuẩn bị](native-miner-ready.jpg) · [Khung vung cúp](native-miner-swing.jpg)
