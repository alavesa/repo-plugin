#!/usr/bin/env python3
"""Writes the default player model, src/main/resources/defaults/player.bbmodel (a Blockbench 5 project).

usage: gen_player_model.py

A Steve-sized blocky player (32 px tall, front = north / -Z, the model's right arm on +X) with a 64x64 texture drawn here,
and the four animations REPO plays:

  idle      a slow breath: the arms and the head move a little
  walk      the arms and legs swing against each other
  speak     the mouth bone moves up and down; it only keyframes the mouth, so it can play on top of idle or walk
  interact  the right arm swings forward and back; it only keyframes that arm

The plugin copies this file to plugins/REPO/models/player.bbmodel when there is none; edit that copy in Blockbench.
Bones the plugin knows by name: "head" (follows where the player looks); the animation names above. Everything else is free.
Re-running overwrites the file in resources/ (a model already in a server's plugin folder is never touched).
"""
import base64
import json
import math
import os
import struct
import uuid
import zlib

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "defaults", "player.bbmodel")
W = H = 64

# ---------------------------------------------------------------- texture

pixels = [[(0, 0, 0, 0)] * W for _ in range(H)]


def fill(x0, y0, x1, y1, rgba):
    for y in range(y0, y1):
        for x in range(x0, x1):
            pixels[y][x] = rgba


def shade(rgb, f):
    return (min(255, int(rgb[0] * f)), min(255, int(rgb[1] * f)), min(255, int(rgb[2] * f)), 255)


def box_regions(u, v, w, h, d):
    """The six faces of a Minecraft box UV layout: name -> (x0, y0, x1, y1), with the brightness each gets."""
    return {
        "up": ((u + d, v, u + d + w, v + d), 1.0),
        "down": ((u + d + w, v, u + d + 2 * w, v + d), 0.6),
        "east": ((u, v + d, u + d, v + d + h), 0.8),
        "north": ((u + d, v + d, u + d + w, v + d + h), 1.0),
        "west": ((u + d + w, v + d, u + 2 * d + w, v + d + h), 0.8),
        "south": ((u + 2 * d + w, v + d, u + 2 * d + 2 * w, v + d + h), 0.9),
    }


def paint_box(u, v, w, h, d, colours):
    """colours: face name -> rgb; "*" is the default."""
    for name, ((x0, y0, x1, y1), f) in box_regions(u, v, w, h, d).items():
        fill(x0, y0, x1, y1, shade(colours.get(name, colours["*"]), f))


SKIN, HAIR, SHIRT, PANTS, SHOES, MOUTH = (224, 172, 140), (86, 58, 36), (58, 134, 160), (52, 56, 104), (40, 40, 44), (120, 30, 40)

# head: skin, hair on top / back / sides' upper half
paint_box(0, 0, 8, 8, 8, {"*": SKIN, "up": HAIR, "south": HAIR})
fill(0, 8, 8, 11, shade(HAIR, 0.8))        # east side hair
fill(16, 8, 24, 11, shade(HAIR, 0.8))      # west side hair
fill(8, 8, 16, 10, shade(HAIR, 1.0))       # fringe on the front
fill(24, 8, 32, 12, shade(HAIR, 0.9))      # back hair, lower
# eyes on the front face (8,8)-(16,16): 2 x 2 px, white with a dark pupil on the outer side
for ex, pupil in ((9, 9), (13, 14)):
    fill(ex, 12, ex + 2, 14, (255, 255, 255, 255))
    fill(pupil, 12, pupil + 1, 14, (40, 50, 90, 255))
# torso, arms, legs
paint_box(16, 16, 8, 12, 4, {"*": SHIRT})
paint_box(40, 16, 4, 12, 4, {"*": SHIRT, "down": SKIN})
paint_box(32, 48, 4, 12, 4, {"*": SHIRT, "down": SKIN})
paint_box(0, 16, 4, 12, 4, {"*": PANTS, "down": SHOES})
paint_box(16, 48, 4, 12, 4, {"*": PANTS, "down": SHOES})
# hands (skin) at the bottom of the arms, shoes at the bottom of the legs
for (u, v) in ((40, 16), (32, 48)):
    for name in ("east", "north", "west", "south"):
        (x0, y0, x1, y1), f = box_regions(u, v, 4, 12, 4)[name]
        fill(x0, y1 - 3, x1, y1, shade(SKIN, f))
for (u, v) in ((0, 16), (16, 48)):
    for name in ("east", "north", "west", "south"):
        (x0, y0, x1, y1), f = box_regions(u, v, 4, 12, 4)[name]
        fill(x0, y1 - 2, x1, y1, shade(SHOES, f))
# mouth: its own box, 4 x 1 x 1 at (0, 32)
paint_box(0, 32, 4, 1, 1, {"*": MOUTH})


def png():
    raw = b"".join(b"\x00" + b"".join(struct.pack("4B", *p) for p in row) for row in pixels)

    def chunk(kind, data):
        c = struct.pack(">I", len(data)) + kind + data
        return c + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


# ---------------------------------------------------------------- geometry

def uid():
    return str(uuid.uuid4())


def faces(u, v, w, h, d):
    out = {}
    for name, ((x0, y0, x1, y1), _f) in box_regions(u, v, w, h, d).items():
        out[name] = {"uv": [x0, y0, x1, y1], "texture": 0}
    return out


def cube(name, frm, to, uvbox, origin):
    return {"name": name, "type": "cube", "uuid": uid(), "box_uv": False, "rescale": False, "locked": False,
            "from": frm, "to": to, "autouv": 0, "color": 0, "origin": origin, "faces": faces(*uvbox)}


elements, groups = [], {}


def group(name, origin, children):
    g = {"name": name, "origin": origin, "rotation": [0, 0, 0], "color": 0, "uuid": uid(), "export": True, "isOpen": True,
         "locked": False, "visibility": True, "autouv": 0, "children": children}
    groups[name] = g
    return g


def add(c):
    elements.append(c)
    return c["uuid"]


head_c = add(cube("head", [-4, 24, -4], [4, 32, 4], (0, 0, 8, 8, 8), [0, 24, 0]))
mouth_c = add(cube("mouth", [-2, 25, -4.4], [2, 26, -3.4], (0, 32, 4, 1, 1), [0, 25.5, -4]))
body_c = add(cube("body", [-4, 12, -2], [4, 24, 2], (16, 16, 8, 12, 4), [0, 12, 0]))
rarm_c = add(cube("right_arm", [4, 12, -2], [8, 24, 2], (40, 16, 4, 12, 4), [6, 22, 0]))
larm_c = add(cube("left_arm", [-8, 12, -2], [-4, 24, 2], (32, 48, 4, 12, 4), [-6, 22, 0]))
rleg_c = add(cube("right_leg", [0, 0, -2], [4, 12, 2], (0, 16, 4, 12, 4), [2, 12, 0]))
lleg_c = add(cube("left_leg", [-4, 0, -2], [0, 12, 2], (16, 48, 4, 12, 4), [-2, 12, 0]))

mouth_g = group("mouth", [0, 25.5, -4], [mouth_c])
head_g = group("head", [0, 24, 0], [head_c, mouth_g])
rarm_g = group("right_arm", [6, 22, 0], [rarm_c])
larm_g = group("left_arm", [-6, 22, 0], [larm_c])
body_g = group("body", [0, 12, 0], [body_c, head_g, rarm_g, larm_g])
rleg_g = group("right_leg", [2, 12, 0], [rleg_c])
lleg_g = group("left_leg", [-2, 12, 0], [lleg_c])
root_g = group("root", [0, 0, 0], [body_g, rleg_g, lleg_g])

# ---------------------------------------------------------------- animations (Blockbench 5: values as they are)
# Rotation about X by +a swings an arm / leg hanging down towards the front (-Z).


def kf(channel, t, x, y, z, interpolation="catmullrom"):
    return {"channel": channel, "time": t, "interpolation": interpolation, "data_points": [{"x": x, "y": y, "z": z}]}


def animator(group_name, keyframes):
    g = groups[group_name]
    return g["uuid"], {"name": group_name, "type": "bone", "keyframes": keyframes}


def swing(group_name, amplitude, length, phase):
    """A sine swing about X over one loop, sampled every eighth of the loop (a closed catmull-rom curve)."""
    frames = []
    for i in range(9):
        t = length * i / 8
        frames.append(kf("rotation", round(t, 4), round(amplitude * math.sin(2 * math.pi * i / 8 + phase), 3), 0, 0))
    return animator(group_name, frames)


def make_animation(name, length, loop, animators):
    return {"name": name, "uuid": uid(), "loop": loop, "override": False, "length": length, "snapping": 20, "selected": False,
            "anim_time_update": "", "blend_weight": "", "start_delay": "", "loop_delay": "",
            "animators": dict(animators)}


# idle: 3 s breath
def breath(group_name, axis_values):
    frames = [kf("rotation", t, *v) for t, v in zip((0, 0.75, 1.5, 2.25, 3.0), axis_values)]
    return animator(group_name, frames)


idle = make_animation("idle", 3.0, "loop", [
    breath("right_arm", [(0, 0, 0), (0, 0, -3), (0, 0, 0), (0, 0, -3), (0, 0, 0)]),
    breath("left_arm", [(0, 0, 0), (0, 0, 3), (0, 0, 0), (0, 0, 3), (0, 0, 0)]),
    breath("head", [(0, 0, 0), (1.5, 0, 0), (0, 0, 0), (1.5, 0, 0), (0, 0, 0)]),
    animator("body", [kf("position", t, 0, y, 0) for t, y in zip((0, 0.75, 1.5, 2.25, 3.0), (0, 0.15, 0, 0.15, 0))]),
])

# walk: 1 s per stride pair; arm opposite to its leg
walk = make_animation("walk", 1.0, "loop", [
    swing("right_leg", 38, 1.0, 0), swing("left_leg", 38, 1.0, math.pi),
    swing("right_arm", 32, 1.0, math.pi), swing("left_arm", 32, 1.0, 0),
    animator("body", [kf("position", round(t, 3), 0, round(0.5 * abs(math.sin(2 * math.pi * t)) - 0.25, 3), 0) for t in (0, 0.125, 0.25, 0.375, 0.5, 0.625, 0.75, 0.875, 1.0)]),
])

# speak: only the mouth. 0.4 s per open-close; it opens downwards and gets taller
speak = make_animation("speak", 0.4, "loop", [
    animator("mouth", [
        kf("position", 0.0, 0, 0, 0), kf("position", 0.1, 0, -0.9, 0), kf("position", 0.2, 0, 0, 0), kf("position", 0.3, 0, -0.5, 0), kf("position", 0.4, 0, 0, 0),
        kf("scale", 0.0, 1, 1, 1), kf("scale", 0.1, 1.15, 2.8, 1), kf("scale", 0.2, 1, 1.2, 1), kf("scale", 0.3, 1.05, 2.0, 1), kf("scale", 0.4, 1, 1, 1),
    ]),
])

# interact: only the right arm swings forward and back
interact = make_animation("interact", 0.4, "once", [
    animator("right_arm", [
        kf("rotation", 0.0, 0, 0, 0), kf("rotation", 0.12, 95, 0, 0), kf("rotation", 0.22, 70, 0, 0), kf("rotation", 0.4, 0, 0, 0),
    ]),
])

project = {
    "meta": {"format_version": "5.0", "model_format": "free", "box_uv": False},
    "name": "player",
    "model_identifier": "",
    "visible_box": [1, 1, 0],
    "variable_placeholders": "",
    "variable_placeholder_buttons": [],
    "timeline_setups": [],
    "unhandled_root_fields": {},
    "resolution": {"width": W, "height": H},
    "elements": elements,
    "outliner": [root_g],
    "textures": [{
        "path": "", "name": "player.png", "folder": "", "namespace": "", "id": "0", "width": W, "height": H,
        "uv_width": W, "uv_height": H, "particle": False, "use_as_default": False, "layers_enabled": False, "sync_to_project": "",
        "render_mode": "default", "render_sides": "auto", "frame_time": 1, "frame_order_type": "loop", "frame_order": "",
        "frame_interpolate": False, "visible": True, "internal": True, "saved": True, "uuid": uid(),
        "source": "data:image/png;base64," + base64.b64encode(png()).decode("ascii"),
    }],
    "animations": [idle, walk, speak, interact],
}

os.makedirs(os.path.dirname(OUT), exist_ok=True)
with open(OUT, "w") as f:
    json.dump(project, f, indent=1)
print("wrote", os.path.normpath(OUT), len(json.dumps(project)) // 1024, "KB")
