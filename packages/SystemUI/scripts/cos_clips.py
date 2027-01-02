#!/usr/bin/env python3
# SPDX-FileCopyrightText: Synkaeon
# SPDX-License-Identifier: Apache-2.0
"""Draws the clips of the ColorOS style, res/raw/cos_*.json.

Run it in packages/SystemUI after a change here. The shapes are made of lines and circles below,
except for the plane and the eye, which are Material icons (Apache-2.0).

A tile clip goes from the color of the state the tile leaves to that of the new one. CosTileLottie
finds them by the names startFill, startStroke, endFill and endStroke.
"""

import json
import math
import os
import re

GRID = 24
SCALE = 4
FPS = 60
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "res", "raw")

SMOOTH = (0.33, 0.0, 0.3, 1.0)
LINEAR = (0.0, 0.0, 1.0, 1.0)
ACCELERATE = (0.5, 0.0, 1.0, 1.0)
DECELERATE = (0.0, 0.0, 0.3, 1.0)


def num(value):
    value = round(value, 3)
    return int(value) if value == int(value) else value


def scaled(point):
    return [num(v * SCALE) for v in point]


# --- Values that change over time ---


def still(value):
    return {"a": 0, "k": value}


def moving(frames, ease=SMOOTH, spatial=False):
    """[frames] are (time, value) or (time, value, the ease up to the next one)."""
    keys = []
    for index, frame in enumerate(frames):
        time, value = frame[:2]
        x1, y1, x2, y2 = frame[2] if len(frame) > 2 else ease
        is_shape = isinstance(value, dict)
        key = {"t": time, "s": [value] if is_shape or not isinstance(value, list) else value}
        if index < len(frames) - 1:
            count = 1 if is_shape or spatial or not isinstance(value, list) else len(value)
            key["o"] = {"x": [x1] * count, "y": [y1] * count}
            key["i"] = {"x": [x2] * count, "y": [y2] * count}
            if spatial:
                key["o"] = {"x": x1, "y": y1}
                key["i"] = {"x": x2, "y": y2}
                key["to"] = [0, 0, 0]
                key["ti"] = [0, 0, 0]
        keys.append(key)
    return {"a": 1, "k": keys}


def places(frames, ease=SMOOTH):
    """Positions in units of the grid."""
    return moving([(f[0], scaled(f[1]) + [0], *f[2:]) for f in frames], ease, spatial=True)


def sizes(frames, ease=SMOOTH):
    """Scales in percent, one number for both directions."""
    fixed = []
    for frame in frames:
        scale = frame[1] if isinstance(frame[1], tuple) else (frame[1], frame[1])
        fixed.append((frame[0], [scale[0], scale[1], 100], *frame[2:]))
    return moving(fixed, ease)


# --- Shapes, in units of the grid ---


class Path:
    """A path of lines and curves, with the arcs of SVG turned into curves."""

    def __init__(self):
        self.points = []
        self.closed = False

    def to(self, x, y):
        self.points.append([(x, y), (x, y), (x, y)])
        return self

    def curve(self, x1, y1, x2, y2, x, y):
        self.points[-1][2] = (x1, y1)
        self.points.append([(x, y), (x2, y2), (x, y)])
        return self

    def arc(self, cx, cy, radius, start, end):
        """Goes round a center from one angle to another, in degrees clockwise from the right."""
        count = max(1, math.ceil(abs(end - start) / 90 - 1e-6))
        step = math.radians((end - start) / count)
        reach = 4 / 3 * math.tan(step / 4) * radius
        angle = math.radians(start)
        x, y = cx + radius * math.cos(angle), cy + radius * math.sin(angle)
        if not self.points or math.dist(self.points[-1][0], (x, y)) > 1e-3:
            self.to(x, y)
        for _ in range(count):
            x, y = self.points[-1][0]
            after = angle + step
            nx, ny = cx + radius * math.cos(after), cy + radius * math.sin(after)
            self.curve(
                x - reach * math.sin(angle),
                y + reach * math.cos(angle),
                nx + reach * math.sin(after),
                ny - reach * math.cos(after),
                nx,
                ny,
            )
            angle = after
        return self

    def close(self):
        first, last = self.points[0], self.points[-1]
        if len(self.points) > 1 and math.dist(first[0], last[0]) < 1e-3:
            first[1] = last[1]
            self.points.pop()
        self.closed = True
        return self

    def value(self):
        return {
            "c": self.closed,
            "v": [scaled(p) for p, _, _ in self.points],
            "i": [scaled((i[0] - p[0], i[1] - p[1])) for p, i, _ in self.points],
            "o": [scaled((o[0] - p[0], o[1] - p[1])) for p, _, o in self.points],
        }

    def shape(self):
        return {"ty": "sh", "ks": still(self.value())}


def line(*points):
    path = Path()
    for x, y in points:
        path.to(x, y)
    return path


def circle(cx, cy, radius):
    return Path().arc(cx, cy, radius, 0, 360).close()


def polygon(corners):
    """A closed shape of (x, y, the radius of the corner)."""
    path = Path()
    for index, (x, y, radius) in enumerate(corners):
        before, after = corners[index - 1], corners[(index + 1) % len(corners)]
        into, out = math.dist(before[:2], (x, y)), math.dist(after[:2], (x, y))
        a = ((before[0] - x) / into, (before[1] - y) / into)
        b = ((after[0] - x) / out, (after[1] - y) / out)
        angle = math.acos(max(-1, min(1, a[0] * b[0] + a[1] * b[1])))
        cut = radius / math.tan(angle / 2)
        reach = cut - 4 / 3 * math.tan((math.pi - angle) / 4) * radius
        path.to(x + a[0] * cut, y + a[1] * cut)
        path.curve(
            x + a[0] * reach,
            y + a[1] * reach,
            x + b[0] * reach,
            y + b[1] * reach,
            x + b[0] * cut,
            y + b[1] * cut,
        )
    path.closed = True
    return path


def box(left, top, right, bottom, radius):
    return polygon([(x, y, radius) for x, y in
                    ((left, top), (right, top), (right, bottom), (left, bottom))])


def svg(data):
    """The M, L, H, V, C, S and Z commands of an icon, as a list of paths."""
    paths = []
    x = y = 0
    control = None
    for command, rest in re.findall(r"([a-zA-Z])([^a-zA-Z]*)", data):
        values = [float(v) for v in re.findall(r"-?(?:\d+\.?\d*|\.\d+)", rest)]
        relative = command.islower()
        kind = command.upper()
        if kind == "Z":
            paths[-1].close()
            x, y = paths[-1].points[0][0]
            continue
        size = {"M": 2, "L": 2, "H": 1, "V": 1, "C": 6, "S": 4}[kind]
        for start in range(0, len(values), size):
            part = values[start : start + size]
            dx, dy = (x, y) if relative else (0, 0)
            if kind == "H":
                x = part[0] + dx
            elif kind == "V":
                y = part[0] + dy
            else:
                part = [v + (dy if i % 2 else dx) for i, v in enumerate(part)]
            if kind in "CS":
                if kind == "S":
                    first = (2 * x - control[0], 2 * y - control[1]) if control else (x, y)
                    part = [*first, *part]
                paths[-1].curve(*part)
                control = part[2:4]
                x, y = part[4:]
                continue
            control = None
            if kind in "ML":
                x, y = part
            if kind == "M" and start == 0:
                paths.append(Path())
            paths[-1].to(x, y)
    return paths


# --- Layers ---


def transform(position=None, scale=None, rotation=None, opacity=None, anchor=(12, 12)):
    return {
        "a": still(scaled(anchor) + [0]),
        "p": position or still(scaled(anchor) + [0]),
        "s": scale or still([100, 100, 100]),
        "r": rotation or still(0),
        "o": opacity or still(100),
    }


def group(shapes, paint, opacity=None):
    plain = {
        "ty": "tr",
        "a": still([0, 0]),
        "p": still([0, 0]),
        "s": still([100, 100]),
        "r": still(0),
        "o": opacity or still(100),
    }
    return {"ty": "gr", "nm": "shape", "it": [*shapes, paint, plain]}


def fill(name, opacity=100, color=(1, 1, 1)):
    return {"ty": "fl", "nm": name, "c": still([*color, 1]), "o": still(opacity), "r": 2}


def stroke(name, width, opacity=100):
    return {
        "ty": "st",
        "nm": name,
        "c": still([1, 1, 1, 1]),
        "o": still(opacity),
        "w": still(num(width * SCALE)),
        "lc": 2,
        "lj": 2,
    }


def fades(start, end):
    """The old color stays below the new one until that is almost there, without a dark moment."""
    middle = (start + end) // 2
    return (
        moving([(middle, 100), (end, 0)], LINEAR),
        moving([(start, 0), (end, 100)], LINEAR),
    )


def two_colors(paths, start, end, width=None):
    """The same shape in both colors, filled or as lines of [width]."""
    shapes = [path.shape() for path in paths]
    kind = "Fill" if width is None else "Stroke"
    old, new = fades(start, end)

    def paint(name):
        return fill(name + kind) if width is None else stroke(name + kind, width)

    return [group(shapes, paint("end"), new), group(shapes, paint("start"), old)]


def write(name, layers, length, size=GRID * SCALE, fps=FPS):
    clip = {
        "v": "5.9.0",
        "fr": fps,
        "ip": 0,
        "op": length,
        "w": size,
        "h": size,
        "nm": name,
        "ddd": 0,
        "assets": [],
        "layers": [
            {
                "ddd": 0,
                "ind": index + 1,
                "ty": 4,
                "nm": f"part {index + 1}",
                "sr": 1,
                "ks": ks,
                "ao": 0,
                "shapes": shapes,
                "ip": 0,
                "op": length + 1,
                "st": 0,
                "bm": 0,
            }
            for index, (ks, shapes) in enumerate(layers)
        ],
    }
    with open(os.path.join(OUT, name + ".json"), "w", encoding="utf-8") as file:
        json.dump(clip, file, separators=(",", ":"))
        file.write("\n")


# --- Tiles ---


def airplane():
    """The plane takes off and levels out."""
    plane = svg(
        "M21,16v-2l-8-5V3.5C13,2.67,12.33,2,11.5,2S10,2.67,10,3.5V9l-8,5v2l8-2.5V19l-2,1.5V22"
        "l3.5-1l3.5,1v-1.5L13,19v-5.5L21,16z"
    )
    move = transform(
        anchor=(11.5, 12),
        position=places([(0, (12, 12)), (8, (12, 11.2)), (20, (12, 12))]),
        scale=sizes([(0, 104), (8, (98, 106)), (20, 104)]),
    )
    write("cos_tile_airplane_on", [(move, two_colors(plane, 0, 14))], 22)


def bluetooth():
    """The line of the rune is taken away from its start and drawn again."""
    rune = line((6.2, 7), (17, 16.8), (12, 21.4), (12, 2.6), (17, 7.2), (6.2, 17)).shape()

    def part(name, start, end):
        trim = {"ty": "tm", "s": start, "e": end, "o": still(0), "m": 1}
        return group([rune, trim], stroke(name, 2.1))

    shapes = [
        part("endStroke", still(0), moving([(9, 0), (34, 100)])),
        part("startStroke", moving([(0, 0), (16, 100)]), still(100)),
    ]
    write("cos_tile_bluetooth_on", [(transform(), shapes)], 36)


def cellular():
    """Two arrows that are pushed in their directions, one after the other."""

    def arrow(x, tip, tail, head, start):
        paths = [line((x, tail), (x, tip)), line((x - 3.7, head), (x, tip), (x + 3.7, head))]
        way = -2 if tip < tail else 2
        move = transform(
            position=places(
                [
                    (start, (12, 12)),
                    (start + 9, (12, 12 + way)),
                    (start + 19, (12, 12 - way * 0.35)),
                    (start + 27, (12, 12)),
                ]
            )
        )
        # One line, so that its parts don't show where they meet in a see-through color.
        return move, two_colors(paths, start, start + 14, 2.3)

    write(
        "cos_tile_cellular_on",
        [arrow(7.2, 4, 20, 7.9, 0), arrow(16.8, 20, 4, 16.1, 6)],
        36,
    )


def dnd():
    """The moon rocks like a cradle."""
    radius, cut_radius, tip = 9.4, 8.2, 0.9
    cut = (16.4, 7.6)
    # A tip touches the outer circle from the inside and the one that is cut out from the outside.
    away = math.dist((12, 12), cut)
    a, b = radius - tip, cut_radius + tip
    along = (a * a - b * b + away * away) / (2 * away)
    side = math.sqrt(a * a - along * along)
    ux, uy = (cut[0] - 12) / away, (cut[1] - 12) / away
    tips = [
        (12 + ux * along - uy * side * s, 12 + uy * along + ux * side * s) for s in (1, -1)
    ]

    def angle(center, point):
        return math.degrees(math.atan2(point[1] - center[1], point[0] - center[0]))

    def after(value, start):
        while value <= start:
            value += 360
        return value

    moon = Path()
    begin = angle((12, 12), tips[0])
    end = after(angle((12, 12), tips[1]), begin)
    moon.arc(12, 12, radius, begin, end)
    moon.arc(*tips[1], tip, end, after(angle(tips[1], cut), end))
    back = angle(cut, tips[1])
    target = angle(cut, tips[0])
    while target >= back:
        target -= 360
    moon.arc(*cut, cut_radius, back, target)
    turn = angle(tips[0], cut)
    moon.arc(*tips[0], tip, turn, after(begin, turn))
    moon.close()
    rock = transform(
        rotation=moving([(0, 0), (12, -32), (26, 12), (38, 0)]),
        scale=sizes([(0, 100), (12, 90), (26, 102), (38, 100)]),
    )
    write("cos_tile_dnd_on", [(rock, two_colors([moon], 2, 20))], 40)


def flashlight():
    """The switch is pushed up and the lens jumps."""
    lens = box(6, 2, 18, 5.2, 1.2)
    body = polygon(
        [
            (6, 6.6, 0.5),
            (18, 6.6, 0.5),
            (17.6, 9, 1.2),
            (15.3, 12, 1.4),
            (15.3, 22, 1.8),
            (8.7, 22, 1.8),
            (8.7, 12, 1.4),
            (6.4, 9, 1.2),
        ]
    )
    slot = box(10.6, 12.2, 13.4, 17.6, 1.35)
    knob = circle(12, 15.9, 0.85)
    jump = transform(position=places([(4, (12, 12)), (10, (12, 10.9)), (20, (12, 12))]))
    push = transform(
        position=places([(0, (12, 12)), (8, (12, 10)), (22, (12, 12))]),
    )
    write(
        "cos_tile_flashlight_on",
        [
            (jump, two_colors([lens], 2, 14)),
            (push, two_colors([knob], 0, 12)),
            (transform(), two_colors([body, slot], 0, 12)),
        ],
        24,
    )


def hotspot():
    """Waves go out from the dot."""
    center = (12, 13.4)
    layers = []
    for index, radius in enumerate((None, 5.4, 9.4)):
        start = index * 6
        if radius is None:
            shapes = two_colors([circle(*center, 2.3)], 0, 12)
        else:
            shapes = two_colors([Path().arc(*center, radius, 145, 395)], start, start + 12, 2)
        grow = transform(
            anchor=center,
            scale=sizes(
                [
                    (start, 100),
                    (start + 7, 80 if radius else 65),
                    (start + 17, 105),
                    (start + 24, 100),
                ]
            ),
        )
        layers.append((grow, shapes))
    write("cos_tile_hotspot_on", layers, 37)


def location():
    """The pin is pressed down, hops and lands."""
    radius = 8
    tip = (12, 22)
    center = (12, 10)
    # Straight sides that touch the circle, cut short by the round tip.
    lean = math.degrees(math.asin(radius / math.dist(center, tip)))
    small = 1.1
    low = tip[1] - small / math.sin(math.radians(lean))
    pin = Path().arc(*center, radius, 180 - lean, 360 + lean)
    pin.arc(12, low, small, lean, 180 - lean)
    pin.close()
    hole = circle(*center, 3)
    hop = transform(
        anchor=tip,
        position=places([(6, tip), (14, (12, 20.9)), (23, tip)]),
        scale=sizes([(0, 100), (6, (110, 84)), (14, (97, 103)), (22, (103, 96)), (29, 100)]),
    )
    write("cos_tile_location_on", [(hop, two_colors([pin, hole], 0, 14))], 30)


def nfc(name, is_on):
    """The letter in the tag is written from one side, or from the other when it turns off."""
    tag = box(3, 3, 21, 21, 4)
    points = [(8.2, 16.4), (8.2, 7.8), (15.8, 16.2), (15.8, 7.6)]
    letter = line(*(points if is_on else points[::-1])).shape()

    def part(name, start, end):
        trim = {"ty": "tm", "s": start, "e": end, "o": still(0), "m": 1}
        return group([letter, trim], stroke(name, 2))

    shapes = [
        part("endStroke", still(0), moving([(12, 0), (34, 100)])),
        part("startStroke", moving([(0, 0), (16, 100)]), still(100)),
    ]
    breath = transform(scale=sizes([(0, 100), (10, 94), (24, 102), (34, 100)]))
    write(name, [(transform(), shapes), (breath, two_colors([tag], 2, 18, 2))], 36)


def night_light(name, is_on):
    """The eye blinks twice and opens wide, or closes slowly and opens again."""
    eye = svg(
        "M12,4.5C7,4.5 2.73,7.61 1,12c1.73,4.39 6,7.5 11,7.5s9.27,-3.11 11,-7.5"
        "c-1.73,-4.39 -6,-7.5 -11,-7.5z"
    )
    ring = circle(12, 12, 5)
    pupil = circle(12, 12, 3)
    if is_on:
        lids = [(0, 100), (7, 12), (14, 100), (21, 30), (33, 106), (44, 100)]
        look = [(21, 100), (33, 125), (44, 100)]
    else:
        lids = [(0, 100), (14, 8), (20, 8), (36, 103), (44, 100)]
        look = [(0, 100), (14, 70), (20, 70), (36, 100)]
    # The lids close around the pupil, so that one takes part in their move.
    lid = sizes([(time, (100, value)) for time, value in lids])
    times = sorted({time for time, _ in lids + look})

    def at(frames, time):
        for (t0, v0), (t1, v1) in zip(frames, frames[1:]):
            if t0 <= time <= t1:
                return v0 + (v1 - v0) * (time - t0) / (t1 - t0)
        return frames[0][1] if time < frames[0][0] else frames[-1][1]

    both = sizes([(t, (num(at(look, t)), num(at(look, t) * at(lids, t) / 100))) for t in times])
    write(
        name,
        [
            (transform(scale=both), two_colors([pupil], 6, 22)),
            (transform(scale=lid), two_colors([*eye, ring], 6, 22)),
        ],
        46,
    )


def rotation(name, is_on):
    """The phone makes half a turn and the arrows run ahead of it, backwards when it turns off."""
    way = 1 if is_on else -1
    phone = box(7.9, 5.6, 16.1, 18.4, 2)
    screen = box(9.8, 7.5, 14.2, 16.5, 0.5)
    arrows = []
    for turned in (False, True):
        arc = Path().arc(12, 12, 9.7, -84, -16)
        end = arc.points[-1][0]
        head = line((end[0] - 3.5, end[1] - 1.0), (end[0], end[1]), (end[0] + 1.1, end[1] - 3.5))
        for path in (arc, head):
            if turned:
                path.points = [[(24 - x, 24 - y) for x, y in point] for point in path.points]
            arrows.append(path)
    turn_phone = transform(
        rotation=moving([(3, -45), (28, -45 + 196 * way), (40, -45 + 180 * way)]),
        scale=sizes([(0, 100), (14, 90), (36, 100)]),
    )
    turn_arrows = transform(
        rotation=moving([(0, 0), (24, 192 * way), (36, 180 * way)]),
        scale=sizes([(0, 100), (10, 92), (20, 92), (34, 100)]),
    )
    write(
        name,
        [
            (turn_phone, two_colors([phone, screen], 2, 20)),
            (turn_arrows, two_colors(arrows, 0, 18, 1.8)),
        ],
        42,
    )


def wifi():
    """The waves fade from the outside in and come back from the dot."""
    center = (12, 19)
    layers = []
    for index, radius in enumerate((None, 5.4, 9.8, 14.2)):
        gone = 9 - index * 3
        back = 9 + index * 6
        if radius is None:
            shape, width = circle(*center, 1.9).shape(), None
        else:
            shape, width = Path().arc(*center, radius, 226, 314).shape(), 2.2

        def part(name, opacity):
            paint = fill(name + "Fill") if width is None else stroke(name + "Stroke", width)
            return group([shape], paint, opacity)

        shapes = [
            part("end", moving([(back, 0), (back + 8, 100)], LINEAR)),
            part("start", moving([(gone, 100), (gone + 8, 0)], LINEAR)),
        ]
        # The dot is still there when its new color comes, so it doesn't change its size.
        swell = [(back - 1, 100, LINEAR), (back, 86), (back + 9, 100)]
        spread = transform(anchor=center, scale=sizes(swell) if index else None)
        layers.append((spread, shapes))
    write("cos_tile_wifi_on", layers, 36)


# --- Media buttons, on a canvas of the same grid ---

GLYPH = 85


def white(paths, opacity=None):
    return [group([path.shape() for path in paths], fill("white", GLYPH), opacity)]


def skip(name, way):
    """The arrow leaves at the bar and a new one follows, over a soft circle."""

    def x(value):
        return 12 + (value - 12) * way

    def sides(corners):
        return polygon([(x(a), b, r) for a, b, r in corners][::way])

    arrow = sides([(7.2, 7, 0.9), (15, 12, 0.9), (7.2, 17, 0.9)])
    bar = sides([(15.4, 7.1, 0.5), (17, 7.1, 0.5), (17, 16.9, 0.5), (15.4, 16.9, 0.5)])

    def arrow_layer(start, end, frames, scales):
        position = places([(start, (x(frames[0]), 12)), (end, (x(frames[1]), 12))])
        opacity = moving([(start, scales[0][0]), (end, scales[0][1])], LINEAR)
        scale = sizes([(start, scales[1][0]), (end, scales[1][1])])
        return (
            transform(position=position, scale=scale, opacity=opacity),
            white([arrow]),
        )

    nudge = transform(
        position=places([(3, (12, 12)), (11, (x(13.3), 12)), (26, (12, 12))]),
    )
    pulse = transform(
        scale=sizes([(0, 55), (16, 100)], DECELERATE),
        opacity=moving([(0, 0), (8, 14), (18, 14), (40, 0)], LINEAR),
    )
    glow = [group([circle(12, 12, 11.6).shape()], fill("white"))]
    write(
        name,
        [
            (nudge, white([bar])),
            arrow_layer(0, 12, (12, 16), ((100, 0), (100, 50))),
            arrow_layer(5, 24, (7, 12), ((0, 100), (50, 100))),
            (pulse, glow),
        ],
        42,
    )


def halves(is_bars):
    """The two halves of the play arrow, or the two bars that they turn into."""
    if is_bars:
        left = [(7.4, 6.9, 0.6), (10.5, 6.9, 0.6), (10.5, 17.1, 0.6), (7.4, 17.1, 0.6)]
        right = [(13.5, 6.9, 0.6), (16.6, 6.9, 0.6), (16.6, 17.1, 0.6), (13.5, 17.1, 0.6)]
    else:
        # Both reach over the middle, and are one shape there.
        slope = 5.4 / 9.6
        top = 6.6

        def edge(x):
            return top + (x - 7.9) * slope

        left = [
            (7.9, top, 0.9),
            (12.4, edge(12.4), 0.01),
            (12.4, 24 - edge(12.4), 0.01),
            (7.9, 24 - top, 0.9),
        ]
        right = [
            (12, edge(12), 0.01),
            (17, edge(17), 0.45),
            (17, 24 - edge(17), 0.45),
            (12, 24 - edge(12), 0.01),
        ]
    return [polygon(left), polygon(right)]


def play_pause(name, to_bars):
    """One of them turns into the other."""
    before, after = halves(not to_bars), halves(to_bars)
    shapes = [
        {"ty": "sh", "ks": moving([(0, a.value()), (15, b.value())])}
        for a, b in zip(before, after)
    ]
    paint = fill("white", GLYPH)
    paint["r"] = 1
    press = transform(scale=sizes([(0, 100), (6, 88), (18, 100)]))
    write(name, [(press, [group(shapes, paint)])], 19)


def voiceprint():
    """Six bars that move like the level of music, over and over."""
    length = 60
    unit = 72 / 30
    # The height of each bar at even steps, in parts of the highest.
    levels = (
        (0.35, 0.7, 0.45, 0.85, 0.5),
        (0.75, 0.4, 1.0, 0.55, 0.9),
        (0.5, 0.95, 0.6, 0.35, 0.8),
        (0.9, 0.5, 0.7, 1.0, 0.4),
        (0.6, 0.8, 0.35, 0.65, 0.95),
        (0.3, 0.55, 0.8, 0.45, 0.6),
    )
    layers = []
    for index, heights in enumerate(levels):
        step = length // len(heights)
        frames = [
            (time * step, [num(2.5 * unit), num(44 * height)])
            for time, height in enumerate((*heights, heights[0]))
        ]
        bar = {
            "ty": "rc",
            "d": 1,
            "s": moving(frames, (0.4, 0.0, 0.6, 1.0)),
            "p": still([num((3.75 + 4.5 * index) * unit), 36]),
            "r": still(num(1.25 * unit)),
        }
        layers.append((transform(anchor=(0, 0)), [group([bar], fill("white", 80))]))
    write("cos_media_voiceprint", layers, length, size=72, fps=30)


def main():
    airplane()
    bluetooth()
    cellular()
    dnd()
    flashlight()
    hotspot()
    location()
    nfc("cos_tile_nfc_on", True)
    nfc("cos_tile_nfc_off", False)
    night_light("cos_tile_night_light_on", True)
    night_light("cos_tile_night_light_off", False)
    rotation("cos_tile_rotation_on", True)
    rotation("cos_tile_rotation_off", False)
    wifi()
    skip("cos_media_next", 1)
    skip("cos_media_previous", -1)
    play_pause("cos_media_pause", True)
    play_pause("cos_media_play", False)
    voiceprint()


if __name__ == "__main__":
    main()
