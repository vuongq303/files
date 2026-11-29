# Old 2.4.0 city upgrade to 2.5.0

The worlds used by the original server and by players were left untouched. This probe used an isolated copy of the published 2.4.0 seed-42 native Plains city save. It booted the exact 2.5.0 artifact in ordinary dedicated Minecraft 26.3 with Fabric Loader 0.20.1, Fabric API 0.167.0+26.3, and Temurin Java 25.0.5.1. The server listened on loopback with online authentication enabled. No player logged in and no test mod was loaded.

- 2.4.0 SHA-256 `f848259ba5cb3ae93d4a0751d6d0de64e3c522d320aa71922f7c2c037bf49b40`
- 2.5.0 SHA-256 `639e98b3df916ae32ac7c25685b6a4747af15a553e2cfa0d467c643454d407ac`

Both first startup and restart reached `Done`, loaded Kingdoms world data, flushed the save, and stopped with exit status 0.

| Checked | Result across both launches |
| --- | --- |
| City, territory and king | Same 256 × 256 Plains city, territory `20eeabd1-b630-4c12-935c-d59670469f43`, owner `fa856ab0-b8c9-3d25-9310-ca9c009941e3`, and native king `85028f3f-4416-315e-9e4e-750de0bc0a01` |
| Realm stock | {FOOD=24, WOOD=20, STONE=20, IRON=54} matches the original |
| Population | Same 137 founded IDs and 133 live serialized native IDs, each occurring once |
| Original palace and gate | All 9 old block probes matched, including the upper bedroom, balcony, fourth-story map table, two tower ladder blocks, old roof ridge, and closed oak gate |
| Original vault | Same 8 unopened chest records and deferred loot seeds, including the original heirloom table |
| Player and marker records | One byte-identical player file with its Command Stick and 3 tracked marker UUID/position/tag records |
| Saved city structure records | Same 2 sampled old layout-2 starts; the rewritten start explicitly saved `CastleVersion=1` |
| Old gate decoding | Same schema-1 physical grand gate decoded by 2.5.0’s exact native codec as closed, 500/500 HP, 8 guards, and legacy fence geometry |

The two old ground sentries were outside the wall in the original save. Their existing Villager UUIDs had moved physically to the inside by the first finished upgrade. Their saved post migrations persisted in both the settlement and gate staffing records, including previous gate duty. The other six guard post assignments and all eight gate staff UUIDs were preserved. The gate remained closed during the probes.

| Existing guard UUID | Original outside post | Saved inside post |
| --- | --- | --- |
| `92d290cf-d429-310e-a047-6487575fe8ef` | `488 77 -623` | `492 77 -630` |
| `a5f2ae30-a7b9-3e2b-b3dc-0443ce953840` | `504 77 -623` | `500 77 -630` |
