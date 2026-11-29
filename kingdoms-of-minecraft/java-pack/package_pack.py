"""Build the Java Edition 26.3 resource pack with Python 3.10 or later."""

import argparse
import json
import tempfile
from pathlib import Path
from zipfile import ZipFile, ZipInfo


ROOT = Path(__file__).resolve().parent
SOURCE = ROOT / "src"
DEFAULT_OUTPUT = ROOT / "build" / "kingdoms-java-resourcepack-26.3.zip"
NAMESPACE = "assets/kingdomsofmc"
MODEL_ID = "kingdomsofmc:item/realm_emblem"
EMBLEM_NAME = "item.kingdomsofmc.realm_emblem"
FILES = (
    "pack.mcmeta",
    "pack.png",
    f"{NAMESPACE}/items/realm_emblem.json",
    f"{NAMESPACE}/lang/en_us.json",
    f"{NAMESPACE}/lang/vi_vn.json",
    f"{NAMESPACE}/models/item/realm_emblem.json",
    f"{NAMESPACE}/textures/item/realm_emblem.png",
)


def package(output):
    entries = {name: (SOURCE / name).read_bytes() for name in FILES}
    metadata = json.loads(entries["pack.mcmeta"])["pack"]
    if metadata["min_format"] != [97, 1] or metadata["max_format"] != [97, 1]:
        raise ValueError("The pack must target the Minecraft Java 26.3 resource format (97.1)")

    item = json.loads(entries[f"{NAMESPACE}/items/realm_emblem.json"])["model"]
    model = json.loads(entries[f"{NAMESPACE}/models/item/realm_emblem.json"])
    if item != {"type": "minecraft:model", "model": MODEL_ID} or model["textures"]["layer0"] != MODEL_ID:
        raise ValueError("The item definition, model and texture must share the emblem ID")

    english = json.loads(entries[f"{NAMESPACE}/lang/en_us.json"])
    vietnamese = json.loads(entries[f"{NAMESPACE}/lang/vi_vn.json"])
    if english.keys() != vietnamese.keys() or EMBLEM_NAME not in english:
        raise ValueError("English and Vietnamese translations must share the same keys")

    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as temporary_directory:
        temporary_pack = Path(temporary_directory) / output.name
        with ZipFile(temporary_pack, "w") as archive:
            for name, data in entries.items():
                entry = ZipInfo(name, (1980, 1, 1, 0, 0, 0))
                entry.create_system = 3
                entry.external_attr = 0o100644 << 16
                archive.writestr(entry, data)
        with ZipFile(temporary_pack) as archive:
            if archive.testzip() is not None or archive.namelist() != list(FILES):
                raise ValueError("Archive integrity check failed")
        temporary_pack.replace(output)
    print(f"Validated {len(entries)} files in {output.resolve()}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    arguments = parser.parse_args()
    if arguments.output.suffix != ".zip":
        parser.error("--output must have a .zip extension")
    package(arguments.output)


if __name__ == "__main__":
    main()
