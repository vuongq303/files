# Kiểm thử giao chiến và hiệu năng trên Fabric 26.3

Dedicated dùng Fabric Loader 0.20.1. Lượt đồ họa kết nối Minecraft Client Loader 0.20.0 qua localhost.
Cả hai JVM dùng Java Temurin 25 và API Fabric 0.167.0+26.3. Mỗi JVM giới hạn ở hai bộ xử lý, máy thử có quota chung 4 vCPU.
Sân Flat seed 42 giữ nguyên sáu vật cản, mức Normal, nửa đêm và tầm nhìn 5 chunk. Bộ binh cầm kiếm kim cương, Zombie cầm kiếm sắt. Sân thử nâng máu để duy trì cả hai nhóm 80 thực thể.
Sau 240 tick làm nóng, đo 400 tick và lấy 20 mẫu thực thể đang tick. Đo CPU và RSS qua procfs khoảng mỗi 0,5 giây. 100% CPU bằng một lõi.
Lượt đồ họa dùng cùng camera cố định và lấy FPS gốc khoảng một lần mỗi giây. Lượt máy chủ dùng người quan sát nhúng.
Số liệu không đo chi phí sản xuất nghề, GPU phần cứng hoặc rò rỉ dài hạn.

## Đồ họa 2.18.0

JAR SHA-256 `df974903318be2371e0e71ba5f8b0da15a7485237d6474d1b57926aa3fea7f6c`. Bộ đo SHA-256 `d590b121f9804c103958482fb77ee62e20399525c96e4ed602d82e18ebfa73bd`.

```text
[15:27:47] [Server thread/INFO]: [STDOUT]: BATTLE_ARMED tick=708 soldiers=80 zombies=80 camera=0.5,-34,40.5 yaw=180 pitch=30 gear_guard=diamond_sword gear_zombie=iron_sword
BATTLE_BEGIN tick=948 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 infantry_outfit=80 total_guard_hp=81192.0 total_zombie_hp=81003.9
BATTLE_END tick=1348 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 infantry_outfit=80 total_guard_hp=79208.0 total_zombie_hp=76960.6
BATTLE_RESULT ticks=400 tps=20.002 mspt=11.150 p50=9.199 p95=24.150 p99=48.846 max_aggressive=79 active_snapshots=20
BATTLE_ACTIVITY min_ticking_guards=80 min_ticking_zombies=80 max_guards_with_target=0 max_zombies_with_target=80
```

FPS gốc 10, 10, 10, 11, 11, 9, 9, 9, 9, 10, 8, 8, 7, 11, 11, 10, 10, 10, 11. llvmpipe (LLVM 19.1.7, 256 bits) (Mesa).
Thời gian cgroup bị giới hạn 20,2 ms trong 2/201 kỳ.
Máy chủ 1.254,6 MiB RSS trung vị, 40,8% CPU.
Máy khách 1.447,9 MiB RSS trung vị, 112,6% CPU.
Máy chủ ghi heap sau từng sự kiện G1 ở mức 180 MiB.
Máy khách ghi heap sau từng sự kiện G1 ở mức 270 MiB.

## Đồ họa 2.19.0 phát hành

JAR SHA-256 `d44982e6b0bbd017f0d5781a0d02c8376914f5fb9f0f27c27892bbd35b15312e`. Bộ đo SHA-256 `d590b121f9804c103958482fb77ee62e20399525c96e4ed602d82e18ebfa73bd`.

```text
[15:58:23] [Server thread/INFO]: [STDOUT]: BATTLE_ARMED tick=765 soldiers=80 zombies=80 camera=0.5,-34,40.5 yaw=180 pitch=30 gear_guard=diamond_sword gear_zombie=iron_sword
BATTLE_BEGIN tick=1005 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 infantry_outfit=80 total_guard_hp=81216.0 total_zombie_hp=80907.5
BATTLE_END tick=1405 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 infantry_outfit=80 total_guard_hp=79104.0 total_zombie_hp=76650.7
BATTLE_RESULT ticks=400 tps=20.000 mspt=16.403 p50=11.630 p95=38.709 p99=134.485 max_aggressive=79 active_snapshots=20
BATTLE_ACTIVITY min_ticking_guards=80 min_ticking_zombies=80 max_guards_with_target=0 max_zombies_with_target=80
```

FPS gốc 10, 11, 8, 6, 5, 5, 9, 8, 9, 10, 10, 10, 11, 9, 8, 10, 9, 11, 10. llvmpipe (LLVM 19.1.7, 256 bits) (Mesa).
Thời gian cgroup bị giới hạn 6,3 ms trong 2/201 kỳ.
Máy chủ 1.232,9 MiB RSS trung vị, 59,6% CPU.
Máy khách 1.612,9 MiB RSS trung vị, 114,3% CPU.
Máy chủ ghi heap sau từng sự kiện G1 ở mức 177 MiB.
Máy khách ghi 0 sự kiện G1 trong cửa sổ lấy mẫu.

## Dedicated 2.18.0

JAR SHA-256 `df974903318be2371e0e71ba5f8b0da15a7485237d6474d1b57926aa3fea7f6c`. Bộ đo SHA-256 `395718d5a3e85f02458200b6b429e3299f6453f36f2119a8acd294798402ec2e`.

```text
[15:29:03] [Server thread/INFO]: [STDOUT]: BATTLE_ARMED tick=24 soldiers=80 zombies=80 camera=0.5,-34,40.5 yaw=180 pitch=30 gear_guard=diamond_sword gear_zombie=iron_sword
BATTLE_BEGIN tick=264 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 total_guard_hp=81024.0 total_zombie_hp=79536.8
BATTLE_END tick=664 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 total_guard_hp=78928.0 total_zombie_hp=73854.2
BATTLE_RESULT ticks=400 tps=19.998 mspt=13.836 p50=11.069 p95=29.009 p99=68.113 max_aggressive=80 active_snapshots=20 max_navigating=23
BATTLE_ACTIVITY min_ticking_guards=80 min_ticking_zombies=80 max_guards_with_target=0 max_zombies_with_target=80
```

Thời gian cgroup bị giới hạn 788,6 ms trong 25/197 kỳ.
Máy chủ 1.325,0 MiB RSS trung vị, 47,9% CPU.
Máy chủ ghi 0 sự kiện G1 trong cửa sổ lấy mẫu.

## Dedicated 2.19.0 trước phát hành

JAR SHA-256 `6d63ca034f9d26cf6169d9ab2ab5926cedf1bc761f09206f96d082189f057ce9`. Bộ đo SHA-256 `395718d5a3e85f02458200b6b429e3299f6453f36f2119a8acd294798402ec2e`.

```text
[15:52:20] [Server thread/INFO]: [STDOUT]: BATTLE_ARMED tick=30 soldiers=80 zombies=80 camera=0.5,-34,40.5 yaw=180 pitch=30 gear_guard=diamond_sword gear_zombie=iron_sword
BATTLE_BEGIN tick=270 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 total_guard_hp=80984.0 total_zombie_hp=79633.2
BATTLE_END tick=670 soldiers=80 zombies=80 normalized_guard=80 normalized_zombie=80 total_guard_hp=79128.0 total_zombie_hp=74412.1
BATTLE_RESULT ticks=400 tps=20.002 mspt=9.068 p50=7.859 p95=12.903 p99=39.048 max_aggressive=80 active_snapshots=20 max_navigating=27
BATTLE_ACTIVITY min_ticking_guards=80 min_ticking_zombies=80 max_guards_with_target=0 max_zombies_with_target=80
```

Thời gian cgroup bị giới hạn 0,0 ms trong 0/196 kỳ.
Máy chủ 1.206,2 MiB RSS trung vị, 32,1% CPU.
Máy chủ ghi heap sau từng sự kiện G1 ở mức 176 MiB.
