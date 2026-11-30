# Kiểm thử giấc ngủ sau khi mở lại thế giới

Máy chủ Dedicated chạy JAR Kingdoms of Minecraft 2.13.0 có SHA-256 `097f7c93ff8172df090964b37c35cc6de08fe811b7368242c9fa359a1b701bdf` trên Minecraft Java 26.3, Fabric Loader 0.20.1, Fabric API 0.167.0+26.3 và JDK 25. Máy chủ mở bản sao save 2.12.0 đã dừng vào nửa đêm ở mốc đồng hồ 42000 và báo `Done`.

Lượt thử theo dõi hai thành đã sinh trong cùng thế giới seed 42. Máy chủ lấy mẫu sau 400 tick kể từ lúc cả hai thành tải đủ và ổn định. Người thử giữ các chunk hoạt động mà không di chuyển cư dân. Bộ kiểm tra đối chiếu trạng thái ngủ với block giường đang được chiếm dụng.

| Thành | Giường có người ngủ trong save 2.12.0 | Sau khi mở lại với 2.13.0 | Sau khi trời sáng |
| --- | ---: | ---: | ---: |
| `(496, 77, -752)` | 34/42 | 42/42 | 0/42 |
| `(1488, 64, 976)` | 36/42 | 42/42 | 0/42 |

Hai thành giữ nguyên 49 UUID cư dân mỗi thành và 42 vị trí nhà được ghi nhận. Đối chiếu dữ liệu lưu theo UUID cho thấy cả 14 cư dân còn thức ở bản 2.12.0 đều có thời điểm ngủ mới sau khi mở lại với 2.13.0. Vị trí giường được gán cho từng người giữ nguyên. Máy chủ lưu bản sao và thoát bình thường.

Số liệu trước khi nâng cấp và thông tin hình học của lối tiếp cận chân giường nằm trong báo cáo 2.12.0. [Báo cáo kiểm thử 2.12.0](../2.12.0/native-world-cycle.md)
