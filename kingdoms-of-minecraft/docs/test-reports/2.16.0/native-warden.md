# Kiểm thử Warden Golem trong Minecraft Fabric 26.3

Dedicated Server dùng Fabric Loader 0.20.1 và Client dùng 0.20.0. Cả hai chạy Temurin 25.0.5.1+2 với Fabric API 0.167.0+26.3. Máy khách dựng hình qua OpenGL 4.5 và Mesa llvmpipe ở 1.024 × 768. Trong mỗi lượt, cả hai tiến trình nhận cùng một JAR và thoát mã 0.

| JAR đã chạy | SHA-256 |
|---|---|
| 2.15.0 | `d0b8c217fd5a0f2e40d6a526c5e1276c03807c92668b0e475e70e3602df0591c` |
| 2.16.0 | `e7cb71701731cab686849f4a6b31fc36d32261c0d79d803ab3bb1915dab74a77` |

Mỗi lượt bắt đầu với bản sao riêng của cùng thế giới seed `42`. Golem đã thuộc vương quốc giữ UUID `9d17b551-490c-379c-9e56-fb40e0bdf9e3`. Cảnh thử cố định hai Golem trên cùng một bệ và dùng chung góc máy, hướng sáng và thiết lập hiển thị. Tệp `level.dat`, dữ liệu khu định cư, dữ liệu cổng và hai tệp vùng entity của thế giới nguồn giữ nguyên SHA-256 sau khi thử.

- Cả 2.15.0 và 2.16.0 hiển thị toàn bộ thân Warden cùng Iron Golem Vanilla trong một khung hình. Đã kiểm tra góc trực diện, góc xiên và các khoảng cách khoảng 8–42 block. Dedicated nhận diện Warden có 300 máu tối đa và 20 giáp. Golem đối chứng có `PlayerCreated=1`, 100 máu tối đa và giữ ngoại hình Vanilla. [Cảnh trên 2.15.0](native-warden-baseline.png) · [Cảnh trên đúng JAR 2.16.0](native-warden-final.png)
- Trên JAR 2.16.0, tải lại tài nguyên bằng `F3+T` giữ nguyên hình dáng và texture. Hiệu ứng Phát sáng vẽ viền quanh các chi. Server ghi nhận đòn thử giảm máu Warden từ 294 xuống 291. [Sau khi tải tài nguyên](native-warden-reload.png) · [Viền phát sáng](native-warden-outline.png)
- Bộ dựng hình 2.16.0 gửi trực tiếp các mặt của mô hình gốc qua `RenderTypes.entityCutout`. Hiệu ứng Phát sáng dùng lượt vẽ viền riêng. Cả hai lượt kiểm tra trực quan hoàn tất mà nhật ký khách không ghi lỗi tải hay dựng Warden. Hiện tượng chỉ thấy các chấm nhỏ chưa tái hiện được trong cấu hình này. GPU phần cứng, shader bên thứ ba và các cấu hình người chơi khác chưa được kiểm thử.

## Cổng có sẵn trong thế giới cũ

Cổng nâng UUID `a4a352e6-22f8-3f00-869d-9ef219f2036e` giữ vị trí `(496, 77, -689)` sau khi Dedicated 2.16.0 chuyển dữ liệu cổng từ schema 2 lên schema 3. Máy chủ cố định giờ ban ngày rồi ban đêm để kiểm tra block thật ở giữa lối vào. Block giữa lối vào là `minecraft:air` lúc cổng nâng ban ngày và là `minecraft:dark_oak_planks` lúc cổng hạ ban đêm.
