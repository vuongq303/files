#!/usr/bin/env python3
"""Generate original, usable districts for Minecraft 26.3 medieval villages."""

import argparse
import gzip
import json
import struct
from pathlib import Path

from generate_castle import BYTE, COMPOUND, DOUBLE, INT, LIST, STRING, encode, text

WIDTH = 61
HEIGHT = 18
DATA_VERSION = 5023
ROOT = Path(__file__).resolve().parents[1] / "src/main/resources/data"

# Masonry, dressed masonry, wood, pillars, roof, flag colour, glass colour.
PALETTES = {
    "plains": ("stone_bricks", "polished_andesite", "oak", "stripped_oak_log", "spruce", "red", "white"),
    "desert": ("cut_sandstone", "smooth_sandstone", "birch", "stripped_birch_log", "sandstone", "orange", "yellow"),
    "taiga": ("cobblestone", "stone_bricks", "spruce", "stripped_spruce_log", "spruce", "green", "light_gray"),
    "snow": ("polished_deepslate", "calcite", "dark_oak", "stripped_dark_oak_log", "dark_oak", "light_blue", "light_blue"),
    "savanna": ("red_sandstone", "orange_terracotta", "acacia", "stripped_acacia_log", "acacia", "yellow", "orange"),
    "swamp": ("mossy_stone_bricks", "packed_mud", "mangrove", "stripped_mangrove_log", "dark_oak", "purple", "purple"),
    "jungle": ("mossy_cobblestone", "mud_bricks", "jungle", "stripped_jungle_log", "jungle", "lime", "green"),
}
VANILLA_KEYS = ("plains", "desert", "savanna", "snowy", "taiga")


class District:
    def __init__(self, province):
        self.province = province
        self.stone, self.trim, self.wood, self.post, self.roof, self.flag, self.glass = PALETTES[province]
        self.blocks = {}
        self.entities = []

    def put(self, x, y, z, block, **props):
        assert 0 <= x < WIDTH and 0 <= z < WIDTH and 0 <= y < HEIGHT, (x, y, z, block)
        self.blocks[x, y, z] = (block, tuple(sorted(props.items())))

    def floor(self, x0, z0, x1, z1, y, block, **props):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                self.put(x, y, z, block, **props)

    def edge(self, x0, z0, x1, z1, y, block):
        self.floor(x0, z0, x1, z0, y, block)
        self.floor(x0, z1, x1, z1, y, block)
        self.floor(x0, z0, x0, z1, y, block)
        self.floor(x1, z0, x1, z1, y, block)

    def lantern(self, x, y, z):
        self.put(x, y, z, "lantern", hanging="false", waterlogged="false")

    def marker(self, x, y, z, *tags):
        self.entities.append({
            "pos": (LIST, (DOUBLE, (x + 0.5, float(y), z + 0.5))),
            "blockPos": (LIST, (INT, (x, y, z))),
            "nbt": (COMPOUND, {
                "id": (STRING, "minecraft:marker"),
                "Tags": (LIST, (STRING, [*tags, "kingdomsofmc.medieval_biome." + self.province])),
            }),
        })

    def station(self, name, x, y, z):
        self.marker(x, y, z, "kingdomsofmc.medieval_station." + name)

    def stair(self, x, y, z, block, facing):
        self.put(x, y, z, block, facing=facing, half="bottom", shape="straight", waterlogged="false")

    def door(self, x, z, facing="south"):
        for height, half in ((1, "lower"), (2, "upper")):
            self.put(x, height, z, self.wood + "_door", facing=facing, half=half,
                     hinge="left", open="false", powered="false")

    def bed(self, x, y, z, facing="north"):
        dx, dz = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}[facing]
        self.put(x, y, z, self.flag + "_bed", facing=facing, occupied="false", part="foot")
        self.put(x + dx, y, z + dz, self.flag + "_bed", facing=facing, occupied="false", part="head")

    def copper_lamp(self, x, z):
        self.put(x, 1, z, self.wood + "_fence")
        self.put(x, 2, z, self.wood + "_fence")
        self.put(x, 3, z, self.wood + "_planks")
        self.lantern(x, 4, z)

    def banner(self, x, y, z, direction="south"):
        self.put(x, y, z, self.flag + "_wall_banner", facing=direction)

    def shell(self, x0, z0, x1, z1, top=4, stone=False):
        self.floor(x0, z0, x1, z1, 0, self.wood + "_planks")
        for y in range(1, top + 1):
            self.edge(x0, z0, x1, z1, y, self.stone if y == 1 or stone else self.wood + "_planks")
            for x in (x0, x1):
                for z in (z0, z1):
                    self.put(x, y, z, self.post, axis="y")
        for x, z in ((x0 + 2, z0), (x1 - 2, z1), (x0, z0 + 2), (x1, z1 - 2)):
            self.put(x, 2, z, self.glass + "_stained_glass")

    def roof_gable(self, x0, z0, x1, z1, y):
        # Sandstone houses have sheltered flat terraces instead of snow-style pitched roofs.
        if self.province in ("desert", "savanna"):
            self.floor(x0 - 1, z0 - 1, x1 + 1, z1 + 1, y, self.trim)
            for x in range(x0, x1 + 1, 2):
                self.put(x, y + 1, z0, self.stone)
                self.put(x, y + 1, z1, self.stone)
            return
        span = (x1 - x0) // 2
        for rise in range(span + 1):
            for z in range(z0 - 1, z1 + 2):
                self.stair(x0 - 1 + rise, y + rise, z, self.roof + "_stairs", "east")
                self.stair(x1 + 1 - rise, y + rise, z, self.roof + "_stairs", "west")
            for x in range(x0 + rise, x1 - rise + 1):
                self.put(x, y + rise, z0, self.wood + "_planks")
                self.put(x, y + rise, z1, self.wood + "_planks")
        for z in range(z0 - 1, z1 + 2):
            self.put((x0 + x1) // 2, y + span + 1, z, self.roof + "_planks")

    def cottage(self, x0, z0, x1, z1, furniture):
        self.shell(x0, z0, x1, z1, 3)
        door = (x0 + x1) // 2
        self.door(door, z1)
        self.bed(x0 + 1, 1, z0 + 2)
        self.put(x1 - 1, 1, z0 + 1, furniture)
        self.lantern(x1 - 1, 1, z1 - 1)
        self.roof_gable(x0, z0, x1, z1, 4)

    def serialize(self):
        palette, encoded_blocks = {}, []
        # Full blocks are first. This preserves doors, ladders and crops in direct placement.
        def order(item):
            (x, y, z), (block, _) = item
            needs_support = block.endswith(("_door", "_bed", "_wall_banner", "_carpet")) or block in (
                "lantern", "ladder", "wheat", "carrots", "beetroots", "potatoes",
            )
            return needs_support, y, z, x

        for position, state in sorted(self.blocks.items(), key=order):
            encoded_blocks.append({
                "pos": (LIST, (INT, position)),
                "state": (INT, palette.setdefault(state, len(palette))),
            })
        encoded_palette = []
        for name, properties in palette:
            block = {"id": (STRING, "minecraft:" + name)}
            if properties:
                block["properties"] = (COMPOUND, {key: (STRING, val) for key, val in properties})
            encoded_palette.append(block)
        nbt = {
            "DataVersion": (INT, DATA_VERSION),
            "size": (LIST, (INT, (WIDTH, HEIGHT, WIDTH))),
            "palette": (LIST, (COMPOUND, encoded_palette)),
            "blocks": (LIST, (COMPOUND, encoded_blocks)),
            "entities": (LIST, (COMPOUND, self.entities)),
        }
        return gzip.compress(struct.pack(">b", COMPOUND) + text("") + encode(COMPOUND, nbt), mtime=0)


def ground(d):
    substrate = {
        "desert": "smooth_sandstone", "snow": "coarse_dirt", "swamp": "mangrove_planks", "jungle": "packed_mud",
        "savanna": "coarse_dirt", "taiga": "podzol",
    }.get(d.province, "grass_block")
    d.floor(0, 0, 60, 60, 0, substrate)
    # The carriage lanes are five blocks wide. Horizontal crossings lead directly to forge and barracks.
    d.floor(27, 0, 33, 60, 0, d.trim)
    d.floor(0, 28, 60, 32, 0, d.trim)
    d.floor(9, 32, 53, 36, 0, d.trim)
    d.floor(24, 24, 36, 37, 0, d.stone)
    d.floor(28, 24, 32, 37, 0, d.trim)
    d.floor(14, 36, 16, 55, 0, d.trim)
    d.floor(44, 25, 48, 54, 0, d.trim)
    d.floor(26, 53, 34, 59, 0, d.trim)
    if d.province == "swamp":
        d.floor(28, 34, 32, 60, 0, "dark_oak_planks")
        d.floor(34, 29, 55, 31, 0, "mangrove_planks")
        for x in range(32, 55, 3):
            d.put(x, 1, 32, "mangrove_fence")
    # Light the crossings, leaving useful paths and wide turning circles.
    for x, z in ((24, 32), (36, 27), (18, 34), (42, 27), (26, 42), (34, 50)):
        d.copper_lamp(x, z)
    # Town well north-east of the court, away from the forge road.
    d.floor(38, 22, 42, 26, 0, d.stone)
    d.floor(39, 23, 41, 25, 1, "water", level="0")
    d.edge(38, 22, 42, 26, 1, d.trim)
    for x, z in ((38, 22), (42, 22), (38, 26), (42, 26)):
        for y in range(2, 5):
            d.put(x, y, z, d.wood + "_fence")
    d.floor(38, 22, 42, 26, 5, d.wood + "_planks")
    d.station("court", 30, 1, 30)


def keep(d, scale):
    d.floor(18, 6, 42, 24, 0, d.stone)
    d.shell(22, 7, 38, 19, 5, stone=True)
    d.floor(24, 8, 36, 18, 0, d.trim)
    # Three-wide great hall entrance and throne aisle.
    d.floor(29, 19, 31, 24, 0, d.trim)
    for x in range(29, 32):
        for y in range(1, 4):
            d.put(x, y, 19, "air")
    for z in range(10, 18):
        if z != 16:
            d.put(30, 1, z, d.flag + "_carpet")
    d.stair(30, 1, 9, "polished_blackstone_stairs", "south")
    d.put(30, 2, 8, d.stone)
    for x in (28, 32):
        d.put(x, 1, 9, "gold_block")
        d.lantern(x, 2, 9)
    for x in (24, 36):
        d.bed(x, 1, 10)
        d.put(x, 1, 16, "barrel", facing="up", open="false")
    d.put(24, 1, 12, "smoker", facing="east", lit="false")
    d.put(24, 1, 13, "crafting_table")
    d.put(36, 1, 12, "smithing_table")
    d.put(36, 1, 13, "bookshelf")
    for x, z in ((25, 14), (35, 14), (28, 18), (32, 18)):
        d.lantern(x, 1, z)
    d.floor(22, 7, 38, 19, 6, d.wood + "_planks")
    # Private solar and armoury above the hall. Downstairs stairs preserve an open foyer.
    for rise in range(5):
        d.stair(23, 1 + rise, 17 - rise, d.wood + "_stairs", "north")
    for z in (12, 13, 14):
        d.put(23, 6, z, "air")
    d.bed(25, 7, 11)
    d.put(25, 7, 13, "bookshelf")
    d.put(35, 7, 12, "barrel", facing="up", open="false")
    d.put(35, 7, 14, "smithing_table")
    d.floor(27, 10, 33, 13, 7, d.flag + "_carpet")
    d.lantern(26, 7, 17)
    d.lantern(34, 7, 17)
    d.edge(22, 7, 38, 19, 10, d.stone)
    for y in (7, 8, 9):
        d.edge(22, 7, 38, 19, y, d.stone)
    d.floor(22, 7, 38, 19, 10, d.trim)
    if d.province in ("taiga", "snow", "jungle", "plains"):
        for rise in range(3):
            d.floor(23 + rise, 8 + rise, 37 - rise, 18 - rise, 11 + rise, d.roof + "_planks")
    # Tall four-corner stair towers surround the inner courtyard.
    tower_top = {"small": 10, "medium": 12, "large": 14}[scale]
    if d.province in ("desert", "jungle"):
        tower_top += 1
    for x0 in (18, 38):
        for z0 in (6, 20):
            x1, z1 = x0 + 4, z0 + 4
            for y in range(1, tower_top):
                d.edge(x0, z0, x1, z1, y, d.stone)
                d.put(x0 + 2, y, z0 + 1, "ladder", facing="south", waterlogged="false")
            d.floor(x0, z0, x1, z1, tower_top, d.trim)
            d.put(x0 + 2, tower_top, z0 + 1, "ladder", facing="south", waterlogged="false")
            d.put(x0 + 2, tower_top + 1, z0 + 1, "air")
            for x, z in ((x0, z0), (x0, z1), (x1, z0), (x1, z1)):
                d.put(x, tower_top + 1, z, d.stone)
            for y in (1, 2):
                d.put(x0 + 2, y, z1, "air")
            d.put(x0 + 2, tower_top + 1, z1, d.wood + "_fence")
            d.put(x0 + 2, tower_top + 2, z1, d.flag + "_wool")
    for x in (27, 33):
        d.banner(x, 3, 20)
        d.lantern(x, 1, 21)
    for x in (18, 42):
        for z in range(11, 20):
            for y in (1, 2, 3):
                d.put(x, y, z, d.stone)
    d.station("keep", 30, 1, 16)


def wall(d):
    for y in range(1, 6):
        for row in (2, 3, 4):
            d.edge(row, row, WIDTH - row - 1, WIDTH - row - 1, y, d.stone)
    for n in range(2, 59, 2):
        for x, z in ((n, 2), (n, 58), (2, n), (58, n)):
            d.put(x, 6, z, d.stone)
    # Five-wide, three-high gate door bank. Closed at generation, individually openable.
    for x in range(28, 33):
        for z in range(56, 59):
            for y in range(1, 4):
                d.put(x, y, z, "air")
        d.put(x, 1, 57, d.wood + "_fence_gate", facing="north", in_wall="false", open="false", powered="false")
    for x in (26, 34):
        for z in (55, 56):
            for y in range(1, 8):
                d.put(x, y, z, d.stone)
        d.banner(x, 5, 57)
    for x in range(26, 35):
        for z in range(55, 59):
            d.put(x, 8, z, d.trim)
            if x % 2 == 0:
                d.put(x, 9, z, d.stone)
    for x0 in (3, 53):
        for z0 in (3, 53):
            for y in range(1, 7):
                d.edge(x0, z0, x0 + 4, z0 + 4, y, d.stone)
                d.put(x0 + 2, y, z0 + 1, "ladder", facing="south", waterlogged="false")
            d.floor(x0, z0, x0 + 4, z0 + 4, 7, d.trim)
            d.put(x0 + 2, 7, z0 + 1, "ladder", facing="south", waterlogged="false")
            for x, z in ((x0, z0), (x0, z0 + 4), (x0 + 4, z0), (x0 + 4, z0 + 4)):
                d.put(x, 8, z, d.stone)
            inward = z0 + 4 if z0 == 3 else z0
            for y in (1, 2, 3):
                d.put(x0 + 2, y, inward, "air")
            for x in (x0, x0 + 4):
                d.put(x, 6, z0 + 2, "air")
            d.lantern(x0 + 1, 8, z0 + 3)
    for height in range(5):
        for dz in (-1, 0, 1):
            d.stair(52 + height, 1 + height, 18 + dz, d.wood + "_stairs", "east")
            d.stair(8 - height, 1 + height, 33 + dz, d.wood + "_stairs", "west")
    d.station("gate", 30, 1, 55)
    d.station("wall", 57, 6, 30)
    d.station("tower", 55, 8, 55)


def homes(d):
    for x, z, furniture in (
        (7, 38, "barrel"), (17, 38, "crafting_table"), (7, 47, "loom"),
        (17, 47, "bookshelf"), (7, 6, "cartography_table"),
    ):
        d.cottage(x, z, x + 6, z + 6, furniture)
    # Furnished inn with two rooms and a dining area.
    d.shell(5, 25, 10, 33, 3)
    d.door(7, 33)
    d.bed(6, 1, 27)
    d.bed(9, 1, 27)
    d.put(7, 1, 30, d.wood + "_fence")
    d.put(7, 2, 30, d.wood + "_pressure_plate", powered="false")
    d.put(8, 1, 31, "smoker", facing="south", lit="false")
    d.lantern(9, 1, 32)
    d.roof_gable(5, 25, 10, 33, 4)
    d.station("homes", 14, 1, 44)


def craft(d):
    for x, z, station in (
        (47, 7, "stonecutter"), (47, 16, "crafting_table"), (7, 18, "composter"),
    ):
        d.cottage(x, z, x + 6, z + 6, station)
    # Market canopy kiosks are open to the square and provide loom, cartography and trade work sites.
    for x, z, station in ((35, 35, "loom"), (39, 39, "cartography_table"), (35, 45, "fletching_table")):
        for px, pz in ((x, z), (x + 2, z), (x, z + 2), (x + 2, z + 2)):
            for y in (1, 2, 3):
                d.put(px, y, pz, d.wood + "_fence")
        d.floor(x, z, x + 2, z + 2, 4, d.flag + "_wool")
        d.put(x + 1, 1, z, station)
        d.lantern(x + 1, 1, z + 1)
    d.station("market", 36, 1, 40)
    # Material beds lie next to clear worker stands, separate from functional building blocks.
    d.floor(14, 17, 17, 20, 0, d.trim)
    for z in (17, 19):
        for y in (1, 2):
            d.put(14, y, z, d.wood + "_log", axis="y")
    d.put(16, 1, 17, "crafting_table")
    d.put(16, 1, 20, "barrel", facing="up", open="false")
    d.station("carpentry", 15, 1, 18)

    d.floor(43, 17, 46, 22, 0, d.trim)
    for z, material in ((18, "iron_ore"), (19, "stone"), (20, "coal_ore")):
        d.put(44, 1, z, material)
    for z in range(17, 22):
        d.put(43, 1, z, d.wood + "_fence")
    d.put(46, 1, 17, "stonecutter", facing="south")
    d.station("mine", 45, 1, 19)

    d.shell(34, 48, 40, 54, 3)
    d.door(37, 54)
    d.put(35, 1, 49, "barrel", facing="up", open="false")
    d.put(39, 1, 52, "barrel", facing="up", open="false")
    d.lantern(35, 1, 53)
    d.roof_gable(34, 48, 40, 54, 4)
    d.station("warehouse", 37, 1, 51)


def farms(d):
    for x in range(41, 57):
        for z in range(38, 54):
            if x in (46, 47, 48) or z in (44, 45, 46):
                d.put(x, 0, z, d.trim)
            elif x in (42, 52):
                d.put(x, 0, z, "water", level="0")
            else:
                d.put(x, 0, z, "farmland", moisture="7")
                d.put(x, 1, z, ("wheat", "carrots", "potatoes")[(x + z // 3) % 3], age="7")
    d.put(48, 1, 44, "composter", level="0")
    d.put(46, 1, 43, "hay_block", axis="y")
    d.station("farm", 47, 1, 46)


def forge(d):
    d.shell(43, 26, 52, 35, 4, stone=True)
    # Four clear blocks across and three high for an Iron Golem to reach the repair bay.
    for y in range(1, 4):
        for z in range(28, 33):
            d.put(43, y, z, "air")
    d.floor(43, 28, 49, 32, 0, d.trim)
    d.floor(43, 26, 52, 35, 5, d.wood + "_planks")
    for y in range(1, 8):
        d.put(51, y, 27, d.stone)
    d.put(50, 1, 27, "blast_furnace", facing="west", lit="false")
    d.put(50, 1, 29, "anvil", facing="north")
    d.put(50, 1, 31, "grindstone", face="floor", facing="west")
    d.put(50, 1, 33, "smithing_table")
    d.put(49, 1, 34, "barrel", facing="up", open="false")
    d.lantern(44, 1, 34)
    d.lantern(44, 1, 27)
    d.station("forge", 46, 1, 30)


def barracks(d):
    d.shell(11, 26, 21, 35, 4, stone=True)
    for y in range(1, 4):
        for z in (29, 30, 31):
            d.put(21, y, z, "air")
    d.floor(11, 26, 21, 35, 5, d.wood + "_planks")
    for x in (12, 15, 18):
        d.bed(x, 1, 28)
    d.put(12, 1, 34, "barrel", facing="up", open="false")
    d.put(19, 1, 34, "smithing_table")
    d.lantern(13, 1, 34)
    d.lantern(17, 1, 27)
    # Training targets and fenced stable with 3-block access.
    d.floor(24, 37, 26, 45, 0, d.trim)
    for x in (24, 25, 26):
        d.put(x, 1, 44, "hay_block", axis="y")
        d.put(x, 2, 44, "target", power="0")
    d.floor(24, 48, 26, 53, 0, d.wood + "_planks")
    for x in range(24, 27):
        d.put(x, 1, 53, d.wood + "_fence")
    for z in range(48, 54):
        d.put(26, 1, z, d.wood + "_fence")
    d.put(25, 1, 52, "hay_block", axis="y")
    d.station("barracks", 14, 1, 30)


BUILDERS = {
    "ground": ground, "wall": wall, "homes": homes, "craft": craft,
    "farms": farms, "forge": forge, "barracks": barracks,
}


def json_bytes(data):
    return (json.dumps(data, indent=2, ensure_ascii=False) + "\n").encode()


def expected_files():
    generated = {}
    for province in PALETTES:
        folder = ROOT / "kingdomsofmc/structure/medieval" / province
        for name, build in BUILDERS.items():
            district = District(province)
            build(district)
            generated[folder / (name + ".nbt")] = district.serialize()
        for scale in ("small", "medium", "large"):
            district = District(province)
            keep(district, scale)
            generated[folder / ("keep_" + scale + ".nbt")] = district.serialize()
            anchor = District(province)
            anchor.put(30, 0, 30, "gold_block")
            anchor.marker(30, 1, 30, "kingdomsofmc.medieval_settlement", "kingdomsofmc.medieval_scale." + scale)
            generated[folder / ("center_" + scale + ".nbt")] = anchor.serialize()
        vanilla = "snowy" if province == "snow" else province
        stock = vanilla in VANILLA_KEYS
        biomes = "#minecraft:has_structure/village_" + vanilla if stock else "#kingdomsofmc:has_medieval_" + province
        definition = {
            "type": "kingdomsofmc:medieval_village",
            "biomes": biomes,
            "step": "surface_structures",
            "terrain_adaptation": "none",
            "spawn_overrides": {},
            "province": province,
        }
        namespace = "minecraft" if stock else "kingdomsofmc"
        name = "village_" + vanilla if stock else "medieval_" + province
        if stock:
            definition["vanilla"] = {
                "biomes": biomes, "step": "surface_structures", "terrain_adaptation": "beard_thin", "spawn_overrides": {},
                "start_pool": "minecraft:village/" + vanilla + "/town_centers",
                "size": 6, "start_height": {"absolute": 0}, "project_start_to_heightmap": "WORLD_SURFACE_WG",
                "max_distance_from_center": 80, "use_expansion_hack": True,
            }
        generated[ROOT / namespace / "worldgen/structure" / (name + ".json")] = json_bytes(definition)
    for province, biomes in (("swamp", ["swamp", "mangrove_swamp"]), ("jungle", ["jungle", "sparse_jungle", "bamboo_jungle"])):
        generated[ROOT / "kingdomsofmc/tags/worldgen/biome" / ("has_medieval_" + province + ".json")] = json_bytes({
            "values": ["minecraft:" + biome for biome in biomes],
        })
    generated[ROOT / "minecraft/worldgen/structure_set/villages.json"] = json_bytes({
        "placement": {"type": "minecraft:random_spread", "salt": 10387312, "separation": 8, "spacing": 34},
        "structures": [{"structure": "minecraft:village_" + key, "weight": 1} for key in VANILLA_KEYS] + [
            {"structure": "kingdomsofmc:medieval_swamp", "weight": 1},
            {"structure": "kingdomsofmc:medieval_jungle", "weight": 1},
        ],
    })
    generated[ROOT / "minecraft/tags/worldgen/structure/village.json"] = json_bytes({
        "values": ["kingdomsofmc:medieval_swamp", "kingdomsofmc:medieval_jungle"],
    })
    return generated


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Compare generated data with the checked-in resources")
    args = parser.parse_args()
    files = expected_files()
    for path, output in files.items():
        if args.check:
            if not path.exists() or path.read_bytes() != output:
                raise SystemExit("Missing or out-of-date generated resource: " + str(path))
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(output)
    print(f"{'Verified' if args.check else 'Generated'} {len(files)} medieval worldgen resources")


if __name__ == "__main__":
    main()
