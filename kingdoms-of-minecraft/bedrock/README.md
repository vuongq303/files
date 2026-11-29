# Bedrock resource pack

Build from the project root with Python 3.10 or later.

```sh
python3 bedrock/package_pack.py
```

The output is `bedrock/build/kingdoms-bedrock-resourcepack.mcpack`. Open the file
in Minecraft Bedrock to import it locally. For managed distribution, place the
`.mcpack` in the Geyser instance's `packs/` directory and restart Geyser.

This pack provides a pack icon, seven original menu icons and English and
Vietnamese menu strings under `kingdomsofmc.menu.*`. A Geyser extension can use
the assets with Bedrock Forms. For example, the army icon is
`textures/kingdomsofmc/army`. The Java mod uses its server-side commands and
vanilla actors. An optional Forms adapter would need to resolve the menu keys
into text and keep the commands available for clients without the pack. An
unmodified Bedrock client may not offer Vietnamese in its language picker.

The archive has passed structural validation. Import, server distribution and
client display require a Bedrock runtime and have yet to be verified.
