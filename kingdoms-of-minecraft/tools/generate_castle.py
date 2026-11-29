#!/usr/bin/env python3
"""Generate the original undead castle template in Minecraft 26.3's NBT format."""

import argparse
import gzip
import struct
from pathlib import Path

WIDTH = 15
HEIGHT = 8
DATA_VERSION = 5023
OUTPUT = (
    Path(__file__).resolve().parents[1]
    / "src/main/resources/data/kingdomsofmc/structure/undead_castle.nbt"
)
BYTE, INT, DOUBLE, STRING, LIST, COMPOUND = 1, 3, 6, 8, 9, 10


def text(value):
    encoded = value.encode("ascii")
    return struct.pack(">H", len(encoded)) + encoded


def encode(kind, value):
    if kind == BYTE:
        return struct.pack(">b", value)
    if kind == INT:
        return struct.pack(">i", value)
    if kind == DOUBLE:
        return struct.pack(">d", value)
    if kind == STRING:
        return text(value)
    if kind == LIST:
        member, values = value
        return struct.pack(">bi", member, len(values)) + b"".join(
            encode(member, entry) for entry in values
        )
    if kind == COMPOUND:
        return b"".join(
            struct.pack(">b", member) + text(name) + encode(member, entry)
            for name, (member, entry) in value.items()
        ) + b"\x00"
    raise ValueError(f"Unsupported NBT type {kind}")


def build():
    blocks = {}
    tile_entities = {}

    def put(x, y, z, material, **properties):
        blocks[x, y, z] = (material, tuple(sorted(properties.items())))

    def floor(x0, x1, z0, z1, y, material):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                put(x, y, z, material)

    def perimeter(x0, x1, z0, z1, y, material):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x in (x0, x1) or z in (z0, z1):
                    put(x, y, z, material)

    def barrel(x, z, table):
        put(x, 1, z, "barrel", facing="up", open="false")
        tile_entities[x, 1, z] = {
            "id": (STRING, "minecraft:barrel"),
            "LootTable": (STRING, table),
        }

    # A complete air palette clears terrain only inside this template's bounded footprint.
    for y in range(1, HEIGHT):
        floor(0, 14, 0, 14, y, "air")
    floor(0, 14, 0, 14, 0, "cobbled_deepslate")
    floor(6, 8, 0, 13, 0, "polished_andesite")
    for y in range(1, 4):
        perimeter(0, 14, 0, 14, y, "deepslate_bricks")
    for edge in range(0, 15, 2):
        for x, z in ((edge, 0), (edge, 14), (0, edge), (14, edge)):
            put(x, 4, z, "deepslate_tiles")
    for x in range(6, 9):
        for y in (1, 2):
            put(x, y, 0, "air")
        put(x, 3, 0, "polished_blackstone_bricks")
    for x in (5, 9):
        put(x, 1, 1, "soul_lantern", hanging="false", waterlogged="false")

    # Each watchtower has a climbable ladder and battlement at the top.
    for x0 in (0, 12):
        for z0 in (0, 12):
            for y in range(1, 6):
                perimeter(x0, x0 + 2, z0, z0 + 2, y, "deepslate_bricks")
            door_x = 2 if x0 == 0 else 12
            for y in (1, 2):
                put(door_x, y, z0 + 1, "air")
            floor(x0, x0 + 2, z0, z0 + 2, 6, "deepslate_tiles")
            for y in range(1, 7):
                put(x0 + 1, y, z0 + 1, "ladder",
                    facing="east" if x0 == 0 else "west", waterlogged="false")
            for x in (x0, x0 + 2):
                for z in (z0, z0 + 2):
                    put(x, 7, z, "polished_blackstone_bricks")

    # Roofed barracks and provisions. The cross aisle leaves open patrol corridors.
    for x0 in (1, 10):
        for z0 in (4, 8):
            for y in (1, 2, 3):
                perimeter(x0, x0 + 3, z0, z0 + 3, y, "stone_bricks")
            floor(x0, x0 + 3, z0, z0 + 3, 4, "spruce_planks")
            floor(x0 + 1, x0 + 2, z0 + 1, z0 + 2, 0, "spruce_planks")
            inner_wall = x0 + 3 if x0 == 1 else x0
            for y in (1, 2):
                put(inner_wall, y, z0 + 2, "air")

    barrel(2, 5, "minecraft:chests/pillager_outpost")
    barrel(12, 5, "minecraft:chests/village/village_plains_house")
    put(2, 1, 9, "crafting_table")
    put(12, 1, 9, "smithing_table")

    # Command hall, throne and an open fighting yard on the approach.
    for y in (1, 2, 3):
        perimeter(5, 9, 9, 13, y, "polished_blackstone_bricks")
    floor(5, 9, 9, 13, 4, "deepslate_tiles")
    floor(6, 8, 10, 12, 0, "polished_blackstone")
    for y in (1, 2):
        put(7, y, 9, "air")
    for z in (10, 11):
        put(7, 1, z, "red_carpet")
    put(7, 1, 12, "polished_blackstone_stairs", facing="north",
        half="bottom", shape="straight", waterlogged="false")
    for x in (6, 8):
        put(x, 1, 12, "soul_lantern", hanging="false", waterlogged="false")
    put(7, 0, 6, "gold_block")
    for x in (5, 9):
        put(x, 1, 7, "soul_lantern", hanging="false", waterlogged="false")

    palette = {}
    encoded_blocks = []
    # Supporting states go first so attachment blocks can survive live template placement.
    attachments = {"ladder", "red_carpet", "soul_lantern"}
    ordered = sorted(blocks.items(), key=lambda entry: (entry[1][0] in attachments, entry[0][1], entry[0]))
    for position, state in ordered:
        entry = {
            "pos": (LIST, (INT, position)),
            "state": (INT, palette.setdefault(state, len(palette))),
        }
        if position in tile_entities:
            entry["nbt"] = (COMPOUND, tile_entities[position])
        encoded_blocks.append(entry)

    encoded_palette = []
    for material, properties in palette:
        entry = {"id": (STRING, "minecraft:" + material)}
        if properties:
            entry["properties"] = (COMPOUND, {key: (STRING, value) for key, value in properties})
        encoded_palette.append(entry)

    def entity(kind, x, y, z, *tags):
        info = {
            "id": (STRING, "minecraft:" + kind),
            "Tags": (LIST, (STRING, tags)),
        }
        if kind != "marker":
            info["PersistenceRequired"] = (BYTE, 1)
        return {
            "pos": (LIST, (DOUBLE, (x + 0.5, float(y), z + 0.5))),
            "blockPos": (LIST, (INT, (x, y, z))),
            "nbt": (COMPOUND, info),
        }

    guard = "kingdomsofmc.castle_guard"
    archer = "kingdomsofmc.castle_archer"
    entities = [
        entity("marker", 7, 1, 6, "kingdomsofmc.castle_control"),
        entity("zombie", 2, 1, 6, guard),
        entity("zombie", 12, 1, 10, guard),
        entity("zombie", 7, 1, 11, guard, "kingdomsofmc.castle_captain"),
        entity("skeleton", 12, 1, 6, guard, archer),
        entity("skeleton", 2, 1, 10, guard, archer),
    ]
    for entry in entities:
        x, y, z = entry["blockPos"][1][1]
        allowed_feet = {"air", "red_carpet"}
        assert blocks[x, y, z][0] in allowed_feet, (x, y, z)
        assert blocks[x, y + 1, z][0] == "air", (x, y + 1, z)

    return {
        "DataVersion": (INT, DATA_VERSION),
        "size": (LIST, (INT, (WIDTH, HEIGHT, WIDTH))),
        "palette": (LIST, (COMPOUND, encoded_palette)),
        "blocks": (LIST, (COMPOUND, encoded_blocks)),
        "entities": (LIST, (COMPOUND, entities)),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Verify the checked-in template.")
    args = parser.parse_args()
    template = struct.pack(">b", COMPOUND) + text("") + encode(COMPOUND, build())
    if args.check:
        if gzip.decompress(OUTPUT.read_bytes()) != template:
            parser.exit(1, "The checked-in castle template differs from the generator.\n")
    else:
        OUTPUT.parent.mkdir(parents=True, exist_ok=True)
        OUTPUT.write_bytes(gzip.compress(template, mtime=0))


if __name__ == "__main__":
    main()
