# Bedrock resource pack

Build from the project root with Python 3.10 or later.

```sh
python3 bedrock/package_pack.py
```

The output is `bedrock/build/kingdoms-bedrock-resourcepack.mcpack`. Open the file
in Minecraft Bedrock to import it locally. For managed distribution, place the
`.mcpack` in the Geyser instance's `packs/` directory and restart Geyser.

This pack provides the Kingdom Emblem item icon, seven original menu icons and
English and Vietnamese menu strings under `kingdomsofmc.menu.*`. A Geyser
extension can use the menu assets with Bedrock Forms. For example, the army
icon is `textures/kingdomsofmc/army`. The mod uses server-side behavior and
vanilla actors. An unmodified Bedrock client may not offer Vietnamese in its
language picker.

For the optional emblem mapping, use a Geyser build that supports Java 26.3
and v2 custom item mappings. Copy `kingdomsofmc-geyser-mappings.json` from
this directory into Geyser's `custom_mappings/` directory alongside the
pack installation. In the current Geyser configuration, `gameplay.enable-custom-content`
must be enabled. Restart Geyser and accept the server pack when connecting.
The mapping selects vanilla paper that carries the `kingdomsofmc:realm_emblem`
item model. See the [Java pack instructions](../java-pack/README.md) for the
`/give` command and its named-paper fallback.

The archive and mapping references passed structural validation. Bedrock
import, Geyser distribution and crossplay item rendering remain unverified.
[Geyser v2 item mapping loader](https://github.com/GeyserMC/Geyser/blob/1db6e739cbd958285ab96d0f35782de767c2612e/core/src/main/java/org/geysermc/geyser/registry/mappings/versions/item/ItemMappingsReader_v2.java)
