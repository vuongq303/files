# Gói tài nguyên Java Edition 26.3

Từ thư mục gốc dự án, chạy `python java-pack/package_pack.py` với Python 3.10
trở lên. Chép `java-pack/build/kingdoms-java-resourcepack-26.3.zip` vào
`resourcepacks/` của Java Edition, rồi bật gói trong **Options → Resource Packs**.
Giữ nguyên ZIP khi chép.

Gói cung cấp huy hiệu vương quốc và chuỗi tiếng Việt, tiếng Anh. Huy hiệu
chỉ hiển thị trên giấy được đặt model `kingdomsofmc:realm_emblem`. Người có
quyền dùng lệnh Vanilla `/give` có thể tạo giấy huy hiệu từ trong game.

```mcfunction
/give @s minecraft:paper[minecraft:item_model="kingdomsofmc:realm_emblem",minecraft:custom_name={translate:"item.kingdomsofmc.realm_emblem",fallback:"Kingdom Emblem",italic:false}]
```

Nếu nhóm chơi chưa bật gói, hãy trao giấy chỉ kèm tên để ai cũng có thể dùng
hình mặc định.

```mcfunction
/give @s minecraft:paper[minecraft:custom_name={text:"Kingdom Emblem",italic:false}]
```

Gói ảnh và tên hoạt động độc lập với mod. Giấy huy hiệu chỉ là vật phẩm
trang trí. Người chơi vẫn quản lý vương quốc qua giao diện và lệnh của mod.
Để đồng bộ biểu tượng trên Bedrock, xem [gói Bedrock](../bedrock/README.md).

Định dạng tài nguyên 97.1 được đối chiếu với `version.json` bên trong JAR
client gốc. [Metadata Minecraft 26.3 của Mojang](https://piston-meta.mojang.com/v1/packages/daeed026145a189ff7234dcd8ed5b916dc18fa9b/26.3.json)
