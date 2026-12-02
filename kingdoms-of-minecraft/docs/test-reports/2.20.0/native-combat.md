# Đo giao chiến và chuyển động trong Minecraft Java 26.3

Các lượt dùng máy chủ Fabric Loader 0.20.1, Fabric API 0.167.0+26.3 và Temurin 25.0.5.1+2. Lượt đồ họa dùng thêm máy khách Fabric Loader 0.20.0 qua localhost. Mỗi JVM khai báo hai bộ xử lý trong cgroup chung có quota 4 vCPU. Lượt đồ họa dùng Mesa llvmpipe 1.024 × 768 với camera cố định và lấy FPS gốc của Minecraft khoảng mỗi giây.

Mỗi lượt tạo thế giới Flat seed 42 ở độ khó Normal với sáu vật cản và thời gian cố định ở nửa đêm. Tắt sinh mob ngẫu nhiên để giữ quân số. Lính dùng kiếm kim cương thường, Zombie dùng kiếm sắt thường. Bộ đo tăng máu trong riêng sân thử để 80 lính và 80 Zombie sống qua phép đo. Game xử lý sát thương thật ở cả hai phe. Sau 240 tick làm nóng, bộ đo lấy 400 tick. MSPT ghi thời gian giữa hai callback tick phía máy chủ. Hai lượt đồ họa gán trực tiếp vai trò lính. Hai lượt Dedicated đăng ký 80 lính thật trong cùng vương quốc và có thêm 12 dân làng thường, 4 Warden Golem đã được đăng ký.

CPU 100% tương ứng một lõi. RSS là kích thước phần bộ nhớ tiến trình đang lưu trong RAM. Cặp Dedicated theo dõi số lần đổi đối tượng đường đi trong khi đích vẫn trùng ở hai tick liên tiếp, và số cặp đang đi tối thiểu 0,035 block mỗi tick giảm xuống dưới 0,008 block. Đòn đánh và va chạm cũng có thể tạo ra một lần ngừng. Các số đo này phản ánh chuyển động máy chủ trong sân thử. Phiên có máy khách ghi FPS tổng, chưa đo riêng từng khung nội suy thực thể.

## Client kết nối Dedicated Server

SHA-256 bộ đo `d590b121f9804c103958482fb77ee62e20399525c96e4ed602d82e18ebfa73bd`.

### 2.19.1

SHA-256 JAR `5f665b724b3824e08c4001dd9274aad3dd27487a7179c6b805d989bb9230fa59`.

```text
[00:22:48] [Server thread/INFO]: Done (1.169s)! For help, type "help"
[00:23:17] [Server thread/INFO]: KingdomsQA[/127.0.0.1:54778] logged in with entity id 1 at (-5.5, -60.0, -5.5)
[00:23:18] [Server thread/INFO]: [STDOUT]: BATTLE_ARMED tick=582 soldiers=80 zombies=80 camera=0.5,-34,40.5 yaw=180 pitch=30 gear_guard=diamond_sword gear_zombie=iron_sword
BATTLE_BEGIN tick=822 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 infantry_outfit=80 total_guard_hp=81192.0 total_zombie_hp=80921.2
BATTLE_END tick=1222 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 infantry_outfit=80 total_guard_hp=78944.0 total_zombie_hp=76547.4
BATTLE_RESULT ticks=400 tps=20.003 mspt=9.632 p50=9.277 p95=14.072 p99=18.743 max_aggressive=78 active_snapshots=20
BATTLE_ACTIVITY min_ticking_guards=80 min_ticking_zombies=80 max_guards_with_target=0 max_zombies_with_target=80
```

CPU và RSS đo từ procfs ghi nhận máy chủ 37,2% CPU và 1.303,6 MiB RSS trung vị, máy khách 115,0% CPU và 1.439,9 MiB RSS trung vị. Cgroup ghi nhận 0/201 kỳ giới hạn CPU (0,0 ms).

Các mẫu FPS 11, 12, 12, 11, 12, 12, 12, 11, 12, 13, 12, 12, 12, 11, 13, 12, 13, 11, 12.

Máy chủ ghi heap sau 1 lượt G1 Young hoặc Mixed ở mức 175 MiB.

Máy khách ghi heap sau 2 lượt G1 Young hoặc Mixed ở mức 259, 259 MiB.

### 2.20.0

SHA-256 JAR `da48478f967bdb2742607257757965140cb3523d9143d33a300131a6bb225f2d`.

```text
[00:38:54] [Server thread/INFO]: Done (0.961s)! For help, type "help"
[00:39:24] [Server thread/INFO]: KingdomsQA[/127.0.0.1:42682] logged in with entity id 1 at (-3.5, -60.0, -4.5)
[00:39:25] [Server thread/INFO]: [STDOUT]: BATTLE_ARMED tick=626 soldiers=80 zombies=80 camera=0.5,-34,40.5 yaw=180 pitch=30 gear_guard=diamond_sword gear_zombie=iron_sword
BATTLE_BEGIN tick=866 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 infantry_outfit=80 total_guard_hp=81080.0 total_zombie_hp=80962.6
BATTLE_END tick=1266 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 infantry_outfit=80 total_guard_hp=78536.0 total_zombie_hp=77256.8
BATTLE_RESULT ticks=400 tps=19.998 mspt=11.378 p50=9.274 p95=16.142 p99=63.334 max_aggressive=79 active_snapshots=20
BATTLE_ACTIVITY min_ticking_guards=80 min_ticking_zombies=80 max_guards_with_target=0 max_zombies_with_target=80
```

CPU và RSS đo từ procfs ghi nhận máy chủ 40,8% CPU và 1.253,0 MiB RSS trung vị, máy khách 114,5% CPU và 1.446,7 MiB RSS trung vị. Cgroup ghi nhận 1/201 kỳ giới hạn CPU (1,8 ms).

Các mẫu FPS 12, 10, 13, 12, 11, 10, 11, 11, 13, 11, 12, 12, 11, 11, 11, 9, 8, 11, 12.

Máy chủ ghi heap sau 1 lượt G1 Young hoặc Mixed ở mức 178 MiB.

Máy khách ghi heap sau 2 lượt G1 Young hoặc Mixed ở mức 262, 259 MiB.

## Dedicated có dân làng và Warden Golem

SHA-256 bộ đo `4807a313288845ced5f051733375fb59c255c1dd1d274f1ba7f07f5b5fcd54e4`.

### 2.19.1

SHA-256 JAR `5f665b724b3824e08c4001dd9274aad3dd27487a7179c6b805d989bb9230fa59`.

```text
[00:26:18] [Server thread/INFO]: Done (0.867s)! For help, type "help"
[00:26:18] [Server thread/INFO]: KingdomsQA[embedded] logged in with entity id 1 at (0.0, 0.0, 0.0)
[00:26:20] [Server thread/INFO]: [STDOUT]: BATTLE_ARMED tick=29 soldiers=80 zombies=80 camera=0.5,-34,40.5 yaw=180 pitch=30 gear_guard=diamond_sword gear_zombie=iron_sword
BATTLE_BEGIN tick=269 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 total_guard_hp=81192.0 total_zombie_hp=78233.8
BATTLE_END tick=669 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 total_guard_hp=79728.0 total_zombie_hp=68692.2
BATTLE_RESULT ticks=400 tps=19.997 mspt=15.589 p50=11.210 p95=38.286 p99=54.973 max_aggressive=80 active_snapshots=20 max_navigating=19
BATTLE_ACTIVITY min_ticking_guards=80 min_ticking_zombies=80 max_guards_with_target=0 max_zombies_with_target=80
BATTLE_MOTION group=guards active=5761 same_goal_samples=4840 path_replacements=0 abrupt_stops=0
BATTLE_MOTION group=zombies active=28724 same_goal_samples=27310 path_replacements=1 abrupt_stops=66
BATTLE_MOTION group=civilians active=0 same_goal_samples=0 path_replacements=0 abrupt_stops=0
BATTLE_MOTION group=wardens active=1450 same_goal_samples=1285 path_replacements=0 abrupt_stops=4
BATTLE_EXTRAS civilians=12 wardens=4 total_loaded=176
BATTLE_RETAINED cycle=0 tick=789 loaded=0 heap_mib=170.32
BATTLE_RELOADED cycle=1 tick=869 count=176 expected=176
BATTLE_RETAINED cycle=1 tick=989 loaded=0 heap_mib=161.91
BATTLE_RELOADED cycle=2 tick=1069 count=176 expected=176
BATTLE_RETAINED cycle=2 tick=1189 loaded=0 heap_mib=163.21
BATTLE_RELOADED cycle=3 tick=1269 count=176 expected=176
BATTLE_RETAINED cycle=3 tick=1389 loaded=0 heap_mib=162.66
```

CPU và RSS đo từ procfs ghi nhận máy chủ 71,7% CPU và 1.284,1 MiB RSS trung vị. Cgroup ghi nhận 20/201 kỳ giới hạn CPU (754,5 ms).

Máy chủ ghi heap sau 1 lượt G1 Young hoặc Mixed ở mức 177 MiB.

### 2.20.0

SHA-256 JAR `da48478f967bdb2742607257757965140cb3523d9143d33a300131a6bb225f2d`.

```text
[00:40:32] [Server thread/INFO]: Done (1.193s)! For help, type "help"
[00:40:32] [Server thread/INFO]: KingdomsQA[embedded] logged in with entity id 1 at (0.0, 0.0, 0.0)
[00:40:34] [Server thread/INFO]: [STDOUT]: BATTLE_ARMED tick=31 soldiers=80 zombies=80 camera=0.5,-34,40.5 yaw=180 pitch=30 gear_guard=diamond_sword gear_zombie=iron_sword
BATTLE_BEGIN tick=271 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 total_guard_hp=80872.0 total_zombie_hp=78730.0
BATTLE_END tick=671 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 total_guard_hp=78800.0 total_zombie_hp=71713.9
BATTLE_RESULT ticks=400 tps=20.000 mspt=13.530 p50=9.256 p95=29.682 p99=70.502 max_aggressive=80 active_snapshots=20 max_navigating=25
BATTLE_ACTIVITY min_ticking_guards=80 min_ticking_zombies=80 max_guards_with_target=0 max_zombies_with_target=80
BATTLE_MOTION group=guards active=6359 same_goal_samples=5402 path_replacements=0 abrupt_stops=0
BATTLE_MOTION group=zombies active=29945 same_goal_samples=28094 path_replacements=0 abrupt_stops=46
BATTLE_MOTION group=civilians active=0 same_goal_samples=0 path_replacements=0 abrupt_stops=0
BATTLE_MOTION group=wardens active=1449 same_goal_samples=1288 path_replacements=0 abrupt_stops=1
BATTLE_EXTRAS civilians=12 wardens=4 total_loaded=176
BATTLE_RETAINED cycle=0 tick=791 loaded=0 heap_mib=171.96
BATTLE_RELOADED cycle=1 tick=871 count=176 expected=176
BATTLE_RETAINED cycle=1 tick=991 loaded=0 heap_mib=165.48
BATTLE_RELOADED cycle=2 tick=1071 count=176 expected=176
BATTLE_RETAINED cycle=2 tick=1191 loaded=0 heap_mib=164.20
BATTLE_RELOADED cycle=3 tick=1271 count=176 expected=176
BATTLE_RETAINED cycle=3 tick=1391 loaded=0 heap_mib=164.64
```

CPU và RSS đo từ procfs ghi nhận máy chủ 51,8% CPU và 1.203,4 MiB RSS trung vị. Cgroup ghi nhận 0/201 kỳ giới hạn CPU (0,0 ms).

Máy chủ ghi heap sau 1 lượt G1 Young hoặc Mixed ở mức 180 MiB.
