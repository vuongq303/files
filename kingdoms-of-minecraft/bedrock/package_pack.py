"""Validate and package the Bedrock resources with Python 3.10 or later."""

import argparse
import json
import struct
import tempfile
from pathlib import Path
from uuid import UUID
from zipfile import ZIP_STORED, ZipFile, ZipInfo


PACK_DIR = Path(__file__).resolve().parent
SOURCE_DIR = PACK_DIR / "src"
DEFAULT_OUTPUT = PACK_DIR / "build" / "kingdoms-bedrock-resourcepack.mcpack"
MAPPINGS = PACK_DIR / "kingdomsofmc-geyser-mappings.json"
MENU_ICONS = ("realm", "population", "resources", "territory", "army", "building", "diplomacy")
LOCALES = ("en_US", "vi_VN")


def read_strings(name, data):
    strings = {}
    for line in data.decode("utf-8").splitlines():
        key, separator, value = line.partition("=")
        if not separator or not key or not value or key in strings:
            raise ValueError(f"Invalid translation entry in {name}: {line}")
        strings[key] = value
    return strings


def source_entries():
    entries = {
        name: (SOURCE_DIR / name).read_bytes()
        for name in ("manifest.json", "texts/languages.json", "textures/item_texture.json")
    }
    manifest = json.loads(entries["manifest.json"])
    header = manifest["header"]
    module, = manifest["modules"]
    if (
        manifest["format_version"] != 2 or module["type"] != "resources"
        or UUID(header["uuid"]) == UUID(module["uuid"])
        or header["version"] != module["version"]
    ):
        raise ValueError("Invalid resource pack manifest")

    if json.loads(entries["texts/languages.json"]) != list(LOCALES):
        raise ValueError("languages.json differs from the bundled locale files")

    required_keys = {f"kingdomsofmc.menu.{name}" for name in (*MENU_ICONS, "title", "close")}
    required_keys.add("item.kingdomsofmc.realm_emblem")
    for locale in LOCALES:
        name = f"texts/{locale}.lang"
        data = (SOURCE_DIR / name).read_bytes()
        if read_strings(name, data).keys() != required_keys:
            raise ValueError(f"{name} is missing a menu string or contains unexpected keys")
        entries[name] = data

    icons = {"pack_icon.png": 128}
    icons.update({f"textures/kingdomsofmc/{name}.png": 64 for name in MENU_ICONS})
    for icon, size in icons.items():
        data = (SOURCE_DIR / icon).read_bytes()
        if (
            data[:16] != b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR"
            or struct.unpack(">II", data[16:24]) != (size, size)
        ):
            raise ValueError(f"{icon} must be a {size}x{size} PNG")
        entries[icon] = data

    mappings = json.loads(MAPPINGS.read_bytes())
    emblem, = mappings["items"]["minecraft:paper"]
    if mappings["format_version"] != 2 or emblem["model"] != "kingdomsofmc:realm_emblem":
        raise ValueError("The Geyser mapping must select the Java emblem model")
    atlas = json.loads(entries["textures/item_texture.json"])
    texture = atlas["texture_data"][emblem["bedrock_options"]["icon"]]["textures"]
    if atlas["texture_name"] != "atlas.items" or f"{texture}.png" not in entries:
        raise ValueError("The Geyser emblem icon must refer to a bundled Bedrock texture")
    return entries


def package(output):
    entries = source_entries()
    names = sorted(entries)
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as temporary_dir:
        temporary_pack = Path(temporary_dir) / output.name
        with ZipFile(temporary_pack, "w") as pack:
            for name in names:
                entry = ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
                entry.create_system = 3
                entry.external_attr = 0o100644 << 16
                pack.writestr(entry, entries[name], compress_type=ZIP_STORED)
        with ZipFile(temporary_pack) as pack:
            if pack.testzip() is not None or pack.namelist() != names:
                raise ValueError("Archive integrity check failed")
        temporary_pack.replace(output)
    print(f"Validated {len(entries)} files in {output.resolve()}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    arguments = parser.parse_args()
    if arguments.output.suffix != ".mcpack":
        parser.error("--output must have a .mcpack extension")
    package(arguments.output)


if __name__ == "__main__":
    main()
