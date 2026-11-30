#!/usr/bin/env python3
"""Export the Runestone Warden Blockbench model to the client renderer assets."""

import argparse
import base64
import json
import math
import struct
from pathlib import Path


ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/kingdomsofmc"
MODEL_PATH = "models/entity/runestone_warden.json"
TEXTURE_PATH = "textures/entity/runestone_warden.png"
CHANNELS = ("position", "rotation", "scale")
CORNERS = (2, 3, 1, 0)

# Blockbench's box geometry uses these corners and axes for per-face UVs.
FACES = (
    ("east", (1, 0, 0), ((1, 1, 1), (1, 1, 0), (1, 0, 1), (1, 0, 0))),
    ("west", (-1, 0, 0), ((0, 1, 0), (0, 1, 1), (0, 0, 0), (0, 0, 1))),
    ("up", (0, 1, 0), ((0, 1, 0), (1, 1, 0), (0, 1, 1), (1, 1, 1))),
    ("down", (0, -1, 0), ((0, 0, 1), (1, 0, 1), (0, 0, 0), (1, 0, 0))),
    ("south", (0, 0, 1), ((0, 1, 1), (1, 1, 1), (0, 0, 1), (1, 0, 1))),
    ("north", (0, 0, -1), ((1, 1, 0), (0, 1, 0), (1, 0, 0), (0, 0, 0))),
)


def compact(value):
    value = round(value, 9)
    return int(value) if value == int(value) else value


def rotate(vector, rotation):
    """Apply the Blockbench Free Model ZYX Euler rotation, in degrees."""
    x, y, z = vector
    rx, ry, rz = map(math.radians, rotation)
    y, z = y * math.cos(rx) - z * math.sin(rx), y * math.sin(rx) + z * math.cos(rx)
    x, z = x * math.cos(ry) + z * math.sin(ry), -x * math.sin(ry) + z * math.cos(ry)
    x, y = x * math.cos(rz) - y * math.sin(rz), x * math.sin(rz) + y * math.cos(rz)
    return x, y, z


def texture(model):
    width, height = (model["resolution"][axis] for axis in ("width", "height"))
    (atlas,) = model["textures"]
    prefix, encoded = atlas["source"].split(",", 1)
    if prefix != "data:image/png;base64":
        raise ValueError("Expected an embedded PNG texture")
    png = base64.b64decode(encoded, validate=True)
    if png[:16] != b"\x89PNG\r\n\x1a\n\x00\x00\x00\x0dIHDR":
        raise ValueError("Invalid PNG header")
    if struct.unpack(">II", png[16:24]) != (width, height):
        raise ValueError("PNG dimensions differ from the model UV dimensions")
    return width, height, png


def cube_quads(cube, bone_origin, width, height):
    if cube["type"] != "cube" or cube.get("box_uv"):
        raise ValueError(f"Unsupported geometry for {cube['name']}")
    origin = cube["origin"]
    rotation = cube.get("rotation", (0, 0, 0))
    inflate = cube.get("inflate", 0)
    stretch = cube.get("stretch", (1, 1, 1))
    start, end = [], []
    for axis in range(3):
        half_size = (cube["to"][axis] - cube["from"][axis]) / 2
        center = cube["from"][axis] + half_size - origin[axis]
        half_extent = (half_size + inflate) * stretch[axis]
        low, high = center - half_extent, center + half_extent
        start.append(low)
        end.append(high if low != high else high + 0.001)
    coordinates = (start, end)
    offset = [cube_origin - group_origin for cube_origin, group_origin in zip(origin, bone_origin)]
    for side, normal, corners in FACES:
        face = cube["faces"][side]
        if face.get("texture") != 0:
            raise ValueError(f"Unexpected texture on {cube['name']} {side}")
        u0, v0, u1, v1 = face["uv"]
        uv = [(u0, v0), (u1, v0), (u0, v1), (u1, v1)]
        angle = face.get("rotation", 0)
        if angle % 90:
            raise ValueError(f"Unsupported UV rotation on {cube['name']} {side}")
        for _ in range((angle // 90) % 4):
            uv = [uv[2], uv[0], uv[3], uv[1]]

        quad = list(rotate(normal, rotation))
        # This winding is outward and preserves the editor's triangle diagonal.
        for index in CORNERS:
            corner = [coordinates[end_index][axis] for axis, end_index in enumerate(corners[index])]
            quad.extend(value + displacement for value, displacement in zip(rotate(corner, rotation), offset))
            u, v = uv[index]
            quad.extend((u / width, v / height))
        yield [compact(value) for value in quad]


def rig(model, width, height):
    groups = {group["uuid"]: group for group in model["groups"]}
    cubes = {cube["uuid"]: cube for cube in model["elements"]}
    bones, bone_indices = [], {}

    def visit(node, parent, parent_origin):
        group_id = node["uuid"]
        group = groups[group_id]
        origin = group["origin"]
        index = len(bones)
        bone_indices[group_id] = index
        bone = {
            "name": group["name"],
            "parent": parent,
            "pivot": [compact(value - previous) for value, previous in zip(origin, parent_origin)],
            "rotation": group["rotation"],
            "quads": [],
        }
        bones.append(bone)
        for child in node["children"]:
            if isinstance(child, str):
                cube = cubes.pop(child)
                if cube.get("export", True) and cube.get("visibility", True):
                    bone["quads"].extend(cube_quads(cube, origin, width, height))
            else:
                visit(child, index, origin)

    for node in model["outliner"]:
        visit(node, -1, (0, 0, 0))
    if cubes or len(bone_indices) != len(groups):
        raise ValueError("The Blockbench outliner does not cover every bone and cube")
    return bones, bone_indices


def bounds(bones):
    minimum = [math.inf] * 3
    maximum = [-math.inf] * 3
    for index, bone in enumerate(bones):
        for quad in bone["quads"]:
            for start in range(3, len(quad), 5):
                point = quad[start:start + 3]
                ancestor = index
                while ancestor != -1:
                    transform = bones[ancestor]
                    point = [
                        value + pivot
                        for value, pivot in zip(rotate(point, transform["rotation"]), transform["pivot"])
                    ]
                    ancestor = transform["parent"]
                for axis, value in enumerate(point):
                    minimum[axis] = min(minimum[axis], value)
                    maximum[axis] = max(maximum[axis], value)
    return [compact(value) for value in minimum + maximum]


def animations(model, bone_indices):
    result = {}
    for animation in model["animations"]:
        name = animation["name"]
        if (
            animation["loop"] not in ("loop", "once")
            or animation.get("override")
            or any(animation.get(field) for field in ("anim_time_update", "blend_weight", "start_delay", "loop_delay"))
            or name in result
        ):
            raise ValueError(f"Unsupported animation settings in {name}")
        tracks = []
        for group, animator in animation["animators"].items():
            if animator["type"] != "bone" or animator.get("rotation_global") or animator.get("quaternion_interpolation"):
                raise ValueError(f"Unsupported animator in {name}")
            channels = {channel: [] for channel in CHANNELS}
            for keyframe in sorted(animator["keyframes"], key=lambda frame: frame["time"]):
                if keyframe["interpolation"] != "linear":
                    raise ValueError(f"Unsupported interpolation in {name}")
                (point,) = keyframe["data_points"]
                values = [keyframe["time"], *(float(point[axis]) for axis in "xyz")]
                track = channels[keyframe["channel"]]
                if track and track[-4] >= values[0]:
                    raise ValueError(f"Overlapping keys in {name}")
                track.extend(values)
            tracks.append([bone_indices[group], *(channels[channel] for channel in CHANNELS)])
        tracks.sort(key=lambda track: track[0])
        result[name] = {"duration": animation["length"], "loop": animation["loop"] == "loop", "tracks": tracks}
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("--assets", type=Path, default=ASSETS, help="Kingdoms of Minecraft client asset directory")
    args = parser.parse_args()

    model = json.loads(args.model.read_text(encoding="utf-8"))
    if model["meta"]["model_format"] != "free" or model["meta"].get("box_uv"):
        raise ValueError("Expected a Blockbench Free Model with per-face UVs")
    width, height, png = texture(model)
    bones, bone_indices = rig(model, width, height)
    client_model = {
        "format": 1,
        "texture_size": [width, height],
        "bounds": bounds(bones),
        "bones": bones,
        "animations": animations(model, bone_indices),
    }
    model_path = args.assets / MODEL_PATH
    model_path.parent.mkdir(parents=True, exist_ok=True)
    model_path.write_text(
        json.dumps(client_model, separators=(",", ":"), allow_nan=False) + "\n",
        encoding="utf-8",
        newline="\n",
    )
    texture_path = args.assets / TEXTURE_PATH
    texture_path.parent.mkdir(parents=True, exist_ok=True)
    texture_path.write_bytes(png)


if __name__ == "__main__":
    main()
