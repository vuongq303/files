# 2.4.0 old-save upgrade regression

An existing dedicated-server 2.3.0 save from seed 42 was copied before launch. It contains a naturally generated Taiga settlement and was previously saved by the actual 2.3.0 standalone server.

- The original mod has SHA-256 `77f100ab9031a6676c57148226bfd9882b700ef58fa5eaffe89116b530d0f3f4`
- The exact 2.4.0 mod has SHA-256 `f848259ba5cb3ae93d4a0751d6d0de64e3c522d320aa71922f7c2c037bf49b40`
- Minecraft 26.3, Fabric Loader 0.20.1, Fabric API 0.167.0+26.3 and Temurin Java 25.0.5.1
- Bound to loopback with online mode and secure profile settings enabled. No player logged in during these probes.

Both the first upgrade launch and a second launch of the upgraded copy reached normal startup, loaded Kingdoms world data, saved, and exited with status 0.

| Checked | First launch | Restart |
| --- | --- | --- |
| Taiga realm and territory UUIDs, owner, and exact 512 × 512 bounds | Identical | Identical |
| Resources, 36 citizen records and NPC identities, roles and family references | Identical | Identical |
| Saved physical villagers | 35 original UUIDs, each occurring once | Same 35 UUIDs, each occurring once |
| Center, old keep and sampled gate markers | Same 3 UUID/tag records | Same 3 UUID/tag records |
| Native block probes | All 6 passed | All 6 passed |
| Representative player file | Byte-identical, includes original Command Stick | Byte-identical |
| Existing unopened container records | Same 61 loot-table and seed records | Same 61 records |

The vanilla console found the original ruler and the original 512-width city marker on both launches. Sampled blocks were the green-wool throne floor, dark-oak palace roof, cobblestone keep and city walls, closed east-facing spruce gate, and stone at the position where a new-layout vault would have been cut. The console also found the old unopened dungeon chest and its existing loot table. Selected chunks were temporarily loaded for the inspection and the probe tickets were removed before saving.

The old save owner and settlement share UUID `e706be47-a43b-3264-808a-dd74cadafbf2`. The territory UUID is `aa67d72a-b360-4be4-a23d-5cb88968b6d3`. The old city is centered at `1536 76 -1120`. The original fixture and any user worlds were left untouched.
