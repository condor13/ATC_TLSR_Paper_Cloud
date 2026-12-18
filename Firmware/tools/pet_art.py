"""Pager pet scene art -> Firmware/src/pet_art.h

Draws the static pieces of the pet scene (house, tree per season, bunny poses,
lantern post, umbrellas) and stores them as run-length coded 2-bit pixels:
0 paper, 1 ink, 2 red, 3 transparent. Weather, sky, sun/moon, lights, snow caps
and seasonal props are drawn live by the firmware (pet.c).

Coordinates: the scene is 250 x 82 pixels (screen rows 18..99); art is drawn on
the 80-row grid with the ground at row 79 and moved up 2 rows when stored.

    python3 pet_art.py ../src/pet_art.h
"""
import math, random, sys
from PIL import Image, ImageDraw

W, H = 250, 80
BG, INK, RED, CLEAR = 0, 1, 2, 3
BAYER = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]


class Canvas:
    def __init__(self, h=H):
        self.h = h
        self.im = Image.new('P', (W, h), CLEAR)
        self.im.putpalette([245, 245, 245, 17, 17, 17, 200, 30, 30, 120, 160, 220])
        self.d = ImageDraw.Draw(self.im)

    def get(self, x, y):
        return self.im.getpixel((x, y)) if 0 <= x < W and 0 <= y < self.h else None

    def put(self, x, y, c):
        if 0 <= x < W and 0 <= y < self.h:
            self.im.putpixel((int(x), int(y)), c)

    def sprite(self, rows, x, y, ink_only=False):
        m = {'#': INK, 'r': RED, 'o': BG}
        for j, row in enumerate(rows):
            for i, ch in enumerate(row):
                if ch in m and not (ink_only and ch == 'o'):
                    self.put(x + i, y + j, m[ch])

    def blob(self, mask_pts, outline=INK, fill=BG, rough=None):
        """Fill a set of pixels and outline it (4-neighbour, 1 px)."""
        s = set(mask_pts)
        for (x, y) in s:
            self.put(x, y, fill)
        for (x, y) in s:
            if any((x + dx, y + dy) not in s for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                if rough is None or rough.random() > 0.12:
                    self.put(x, y, outline)
        return s


def disc(cx, cy, r):
    return [(x, y) for x in range(int(cx - r) - 1, int(cx + r) + 2)
            for y in range(int(cy - r) - 1, int(cy + r) + 2)
            if (x - cx) ** 2 + (y - cy) ** 2 <= r * r]


# ---------------------------------------------------------------- bunny (1x)
def bunny(kind='normal'):
    Wb, Hb = 32, 41
    g = [['.'] * Wb for _ in range(Hb)]

    def fill_pts(pts):
        for x, y in pts:
            if 0 <= x < Wb and 0 <= y < Hb:
                g[y][x] = 'o'

    def rect(x0, y0, x1, y1):
        fill_pts([(x, y) for x in range(x0, x1 + 1) for y in range(y0, y1 + 1)])

    def ell(cx, cy, rx, ry):
        fill_pts([(x, y) for x in range(Wb) for y in range(Hb)
                  if ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1])

    # left ear, leaning out a little, with a bite out of it
    rect(8, 3, 12, 17); rect(7, 6, 7, 15); rect(9, 2, 11, 2)
    for x, y in ((12, 8), (12, 9), (11, 9)):
        g[y][x] = '.'
    # right ear, tip folded over to the right
    rect(19, 8, 23, 17); rect(20, 4, 28, 8); rect(25, 8, 29, 11); rect(21, 3, 27, 3)
    g[11][29] = '.'
    ell(16, 23, 12.2, 8.6)          # head
    ell(16, 33.5, 8.2, 5.6)         # body
    ell(11, 38.6, 3.6, 1.8); ell(21, 38.6, 3.6, 1.8)  # feet
    # 1 px outline
    o = [r[:] for r in g]
    for y in range(Hb):
        for x in range(Wb):
            if g[y][x] == 'o' and any(not (0 <= x + dx < Wb and 0 <= y + dy < Hb) or g[y + dy][x + dx] == '.'
                                       for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                o[y][x] = '#'
    g = o

    def p(x, y, c):
        g[y][x] = c

    for y in range(5, 15):              # inner ear
        p(9, y, 'r'); p(10, y, 'r')
    for x in range(21, 27):             # ear fold
        p(x, 9, '#')
    for x, y in ((19, 13), (20, 14), (21, 13), (22, 14), (23, 13)):  # zigzag stitches
        p(x, y, '#')
    for x, y in ((13, 17), (15, 17), (17, 17), (14, 16), (14, 18), (16, 16), (16, 18)):  # forehead scar
        p(x, y, '#')
    if kind == 'sleep':
        for x, y in ((9, 22), (10, 23), (11, 23), (12, 22)):
            p(x, y, '#')
    else:
        for x in range(9, 13):
            for y in range(20, 25):
                p(x, y, '#')
        for x, y in ((9, 20), (12, 20), (9, 24), (12, 24)):
            p(x, y, 'o')
        p(10, 21, 'o')
    for x, y in ((19, 20), (23, 20), (20, 21), (22, 21), (21, 22), (20, 23), (22, 23), (19, 24), (23, 24)):
        p(x, y, 'r')                    # the stitched X eye never closes
    p(15, 25, 'r'); p(16, 25, 'r')      # nose
    if kind == 'scared':
        for x, y in ((15, 27), (16, 27), (14, 28), (17, 28), (15, 29), (16, 29)):
            p(x, y, '#')
    else:
        for x, y in ((14, 26), (15, 27), (16, 27), (17, 26), (15, 28), (17, 28), (16, 29)):
            p(x, y, '#')
    p(6, 26, 'r'); p(7, 26, 'r')        # blush
    for y in (32, 34, 36):              # belly seam
        p(16, y, '#')
    for x, y in ((10, 32), (10, 33), (11, 34), (22, 32), (22, 33), (21, 34)):  # arms
        p(x, y, '#')
    if kind == 'scarf':
        for y in (29, 30):
            for x in range(Wb):
                if g[y][x] == 'o':
                    g[y][x] = 'r'
        for y in range(31, 36):
            p(22, y, 'r'); p(23, y, 'r'); p(24, y, '#')
        p(22, 36, '#'); p(23, 36, '#')
    return [''.join(r) for r in g]


ZZZ = ["####....", "..#.....", ".#......", "####....", ".....###", "......#.", ".....###"]


def draw_house(c, lit=False, snow=False, smoke=False, item=None, icicles=False):
    L = INK
    # ---- roof chimney with smoke (behind the roof)
    c.d.rectangle([66, 4, 70, 14], fill=BG, outline=L)
    c.d.line([65, 3, 71, 3], fill=L)
    if smoke:
        for (sx, sy, r) in ((72, -1, 1.5), (77, -5, 2.2)):
            for x, y in disc(sx, sy + 4, r + 0.6):
                if (x - sx) ** 2 + (y - sy - 4) ** 2 > (r - 0.6) ** 2:
                    c.put(x, y, INK)
    # ---- main roof: curved tiles, upturned eaves
    roof = [(0, 23), (3, 26), (91, 26), (94, 23), (88, 24), (72, 12), (20, 12), (6, 24)]
    c.d.polygon(roof, fill=BG, outline=L)
    for k in range(0, 13):                     # tile rows running down the slope
        xt = 22 + k * 4
        xb = 8 + k * 6.6
        c.d.line([xt, 13, round(xb), 25], fill=L)
    for y in (17, 21):
        for x in range(4, 92):
            if c.get(x, y) == BG and (x + y) % 3 == 0:
                c.put(x, y, L)
    c.d.rectangle([18, 10, 74, 12], fill=L)    # ridge beam
    for (x, y) in ((16, 8), (17, 9), (15, 7), (76, 8), (75, 9), (77, 7)):
        c.put(x, y, L)                         # curled ridge ends
    c.d.line([4, 27, 90, 27], fill=L)
    for x in range(6, 90, 4):                  # rafter ends
        c.put(x, 28, L)
    # a crow on the ridge, keeping watch
    c.sprite(["..##.", ".####", "#####", "..#.#"], 38, 6)
    # ---- upper floor
    c.d.rectangle([10, 29, 82, 49], fill=BG, outline=L)
    c.d.line([11, 29, 11, 49], fill=L); c.d.line([81, 29, 81, 49], fill=L)
    # left window with shutters
    c.d.rectangle([14, 31, 30, 42], fill=RED if lit else BG, outline=L)
    c.d.rectangle([16, 33, 28, 40], outline=L)
    c.d.line([22, 33, 22, 40], fill=L)
    if not lit:
        c.sprite(["..##.##..", ".#oo#oo#.", "#########"], 18, 37)   # a cushion on the sill
    c.d.line([13, 43, 31, 43], fill=L)
    # balcony with railing and a potted plant
    c.sprite(["..#.#..", ".#.#.#.", "#.###.#", "..###..", ".#####.", ".#ooo#.", "..###.."], 35, 35)
    c.d.line([33, 42, 63, 42], fill=L); c.d.line([33, 48, 63, 48], fill=L)
    for x in range(33, 64, 3):
        c.d.line([x, 42, x, 48], fill=L)
    # lattice screen
    c.d.rectangle([52, 31, 78, 41], outline=L)
    for y in range(32, 41):
        for x in range(53, 78):
            if (x + y) % 2 == 0:
                c.put(x, y, RED if (lit and (x // 2 + y) % 2 == 0) else L)
    c.d.line([65, 31, 65, 41], fill=L)
    # hanging banner with a carrot on it
    c.d.line([86, 28, 86, 30], fill=L)
    c.sprite(["#######", "#ooooo#", "#oo#oo#", "#o###o#", "#orrro#", "#orrro#", "#oorooo#"[:7], "#ooooo#",
              "#o#o#o#", ".#.#.#."], 83, 30)
    # ---- middle eave
    c.d.polygon([(0, 54), (3, 51), (93, 51), (96, 54)], fill=BG, outline=L)
    c.d.line([2, 55, 94, 55], fill=L)
    for x in range(5, 93, 3):
        c.put(x, 52 + (x % 2), L)
    # ---- ground floor
    c.d.rectangle([8, 56, 84, 79], fill=BG, outline=L)
    # brick wall on the left
    for y in range(58, 79, 3):
        c.d.line([9, y, 31, y], fill=L)
        for x in range(9 + (3 if (y // 3) % 2 else 0), 32, 6):
            c.d.line([x, y, x, y + 2], fill=L)
    c.d.rectangle([13, 60, 26, 72], fill=BG, outline=L)   # lattice vent
    c.d.rectangle([15, 62, 24, 70], outline=L)
    c.d.line([15, 62, 24, 70], fill=L); c.d.line([24, 62, 15, 70], fill=L)
    c.d.line([32, 56, 32, 79], fill=L); c.d.line([33, 56, 33, 79], fill=L)
    c.d.line([83, 56, 83, 79], fill=L)
    # scalloped awning over the open shop front
    c.d.rectangle([34, 56, 82, 59], fill=RED)
    c.d.line([34, 56, 82, 56], fill=L)
    for k in range(7):
        x0 = 34 + k * 7
        c.d.pieslice([x0, 56, x0 + 6, 65], 0, 180, fill=RED, outline=L)
    # counter with goods and a stool
    c.d.rectangle([37, 70, 64, 79], fill=BG, outline=L)
    c.d.line([37, 72, 64, 72], fill=L)
    for x in range(41, 64, 5):
        c.d.line([x, 73, x, 79], fill=L)
    c.sprite(["#.#.#", ".###.", ".rrr.", ".rrr.", "..r.."], 40, 65)          # carrots for sale
    if item == 'pumpkin':
        c.sprite(["..#..", ".###.", "#r#r#", "#r#r#", ".###."], 52, 65)
    elif item == 'flowers':
        c.sprite(["r.r.r", ".#r#.", "..#..", ".###.", ".#o#."], 52, 65)
    elif item == 'candle':
        c.sprite([".#.", "#o#", "#o#", "###"], 54, 66)
    c.d.rectangle([70, 72, 76, 73], fill=L)
    c.d.line([71, 74, 71, 79], fill=L); c.d.line([75, 74, 75, 79], fill=L)
    # ---- staircase up the right side
    c.d.line([84, 52, 103, 79], fill=L)
    c.d.line([88, 52, 107, 79], fill=L)
    for i in range(1, 10):
        y = 52 + i * 3
        x = 84 + i * 19 / 9
        c.d.line([round(x), y, round(x) + 4, y], fill=L)
    c.d.line([86, 46, 105, 73], fill=L)            # hand rail
    c.d.line([105, 73, 105, 79], fill=L)
    # ---- lantern hanging from the eave, left corner
    c.d.line([4, 55, 4, 58], fill=L)
    c.sprite([".###.", "#ooo#", "#o#o#", "#ooo#", "#o#o#", "#ooo#", ".###.", "..#.."], 2, 58)
    if lit:
        for y in (60, 62):
            c.put(4, y, RED)
        c.put(3, 59, RED); c.put(5, 61, RED); c.put(3, 63, RED); c.put(5, 63, RED)
    if snow:
        # snow along everything that faces up: roof slopes, ridge, eaves
        for x in range(0, 108):
            for y in range(0, 79):
                if c.get(x, y) not in (BG, None, CLEAR):
                    if y >= 3 and x not in range(36, 44):
                        c.put(x, y - 1, BG); c.put(x, y - 2, INK)
                    break
    if icicles:
        c.d.line([0, 50, 96, 50], fill=INK)
        for x in range(2, 95):
            if x % 9 == 4:
                c.put(x, 56, INK)               # icicles


def draw_tree(c, season, snow, rnd):
    tips, segs = [], []

    def branch(x, y, ang, ln, w, depth):
        x2, y2 = x + ln * math.cos(ang), y - ln * math.sin(ang)
        segs.append((x, y, x2, y2, w, depth))
        if depth == 0 or y2 < 6:
            tips.append((x2, y2))
            return
        n = 3 if depth >= 3 and rnd.random() < 0.4 else 2
        for k in range(n):
            spread = rnd.uniform(0.32, 0.62)
            a = ang + (spread if k == 0 else -spread if k == 1 else rnd.uniform(-0.15, 0.15))
            branch(x2, y2, a, ln * rnd.uniform(0.68, 0.8), max(1, w - 1), depth - 1)

    # trunk with flared roots
    base = 207
    c.d.polygon([(base - 11, 79), (base - 5, 74), (base - 4, 60), (base - 6, 48), (base + 1, 44),
                 (base + 4, 50), (base + 3, 72), (base + 12, 79)], fill=INK)
    for y in range(52, 77, 3):              # bark
        c.put(base - 2 + (y % 2), y, BG)
        if y % 6 == 1:
            c.put(base + 1, y + 1, BG)
    branch(base - 2, 47, math.pi / 2 + 0.55, 15, 4, 5)
    branch(base + 1, 46, math.pi / 2 - 0.45, 15, 4, 5)
    branch(base - 1, 46, math.pi / 2 + 0.05, 11, 3, 4)
    canopy = set()
    if season == 'summer':
        for (tx, ty) in tips:
            canopy |= set(disc(tx + rnd.uniform(-2, 2), ty + 3, rnd.uniform(6, 9)))
        for (x, y, x2, y2, w, dpt) in segs:
            if dpt <= 3:
                canopy |= set(disc(x2, y2 + 2, 7))
    elif season == 'autumn':
        for (tx, ty) in tips:
            if rnd.random() < 0.55:
                canopy |= set(disc(tx, ty + 1, rnd.uniform(3, 5)))
    canopy = {(x, y) for (x, y) in canopy if 1 <= y < 60 and (x >= 176 or y < 34) and x < W}
    if canopy:
        # a leafy edge: little bumps sticking out of the outline
        edge = [(x, y) for (x, y) in canopy if (x, y - 1) not in canopy or (x + 1, y) not in canopy or (x - 1, y) not in canopy]
        for (x, y) in edge:
            if rnd.random() < 0.18:
                canopy.add((x + rnd.choice((-1, 0, 1)), y - 1))
        c.blob(canopy, rough=rnd)
        for (x, y) in canopy:            # leaf texture
            shade = (0.24 if season == 'summer' else 0.10) + (0.2 if season == 'summer' and (x, y + 4) not in canopy else 0)
            if c.get(x, y) == BG and rnd.random() < shade:
                c.put(x, y, INK if (season == 'summer' or rnd.random() < 0.5) else RED)
                if rnd.random() < 0.4:
                    c.put(x + 1, y + 1, INK)
    for (x, y, x2, y2, w, dpt) in segs:  # branches (behind the leaves at the tips)
        if canopy and dpt <= (2 if season == 'summer' else 1):
            continue
        c.d.line([round(x), round(y), round(x2), round(y2)], fill=INK, width=w)
        if snow and abs(y2 - y) < abs(x2 - x) * 1.2:
            for t in range(0, 11):        # a white cap with an outline on top of the branch
                px, py = x + (x2 - x) * t / 10, y + (y2 - y) * t / 10
                c.put(round(px), round(py) - w // 2 - 1, BG)
                c.put(round(px), round(py) - w // 2 - 2, INK)
    if season == 'spring':
        for (tx, ty) in tips:            # blossoms
            for (dx, dy) in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)):
                c.put(round(tx) + dx, round(ty) + dy, RED)
            c.put(round(tx), round(ty), BG)
        for (x, y, x2, y2, w, dpt) in segs:
            if dpt <= 2 and rnd.random() < 0.6:
                m = rnd.uniform(0.3, 0.8)
                c.put(round(x + (x2 - x) * m), round(y + (y2 - y) * m) - 1, RED)
    # little tombstone under the tree
    c.sprite(["..#####.", ".#ooooo#", "#ooo#ooo#"[:8] + "#", "#o#####o#", "#ooo#ooo#", "#ooo#ooo#",
              "#ooooooo#", "#ooooooo#", "#########"], 229, 71)
    if snow:
        c.d.line([230, 69, 236, 69], fill=INK)
        for x in range(230, 237):
            c.put(x, 70, BG)


def draw_lantern(c, lit, snow):
    x = 126
    c.d.rectangle([x, 44, x + 1, 79], fill=INK)
    c.d.rectangle([x - 2, 76, x + 3, 79], fill=INK)
    c.d.rectangle([x - 1, 41, x + 2, 43], fill=INK); c.put(x, 40, INK); c.put(x + 1, 40, INK)
    c.d.line([x - 10, 46, x, 46], fill=INK); c.d.line([x - 3, 47, x, 50], fill=INK)
    c.put(x - 10, 47, INK)
    c.sprite(["....#....", "..#####..", ".#######.", "#ooooooo#", "#o#ooo#o#", "#o#ooo#o#",
              "#o#ooo#o#", "#o#ooo#o#", "#ooooooo#", ".#######.", "..#####..", "...#.#..."], x - 14, 48)
    if lit:
        for yy in range(52, 56):
            for xx in (x - 11, x - 10, x - 9):
                c.put(xx, yy, RED)
    if snow:
        c.d.line([x - 13, 47, x - 7, 47], fill=INK)
        c.d.line([x - 2, 39, x + 3, 39], fill=INK)


def draw_umbrella(c, mode):
    cx, top = 166, 22
    if mode == 'up':
        c.d.pieslice([cx - 17, top, cx + 17, top + 24], 180, 360, fill=RED, outline=INK)
        for k in range(-16, 17, 8):     # ribs and scalloped edge
            c.d.line([cx, top, cx + k, top + 12], fill=INK)
        for k in range(-17, 17, 8):
            c.d.arc([cx + k, top + 10, cx + k + 8, top + 14], 0, 180, fill=INK)
        c.d.line([cx, top - 3, cx, top], fill=INK)
        c.d.line([cx, top + 12, cx, 70], fill=INK)
    else:                               # blown inside out
        c.d.chord([cx - 17, top - 6, cx + 17, top + 14], 0, 180, fill=RED, outline=INK)
        for k in range(-14, 15, 7):
            c.d.line([cx, top + 13, cx + k, top + 4], fill=INK)
        c.d.line([cx, top + 13, cx, 70], fill=INK)
    c.d.arc([cx - 4, 67, cx, 73], 0, 180, fill=INK)


# ---------------------------------------------------------------- sky pieces
def draw_day_sun(c):
    cx, cy = 114, 15
    c.blob(disc(cx, cy, 7))
    for a in range(12):
        ang = a * math.pi / 6
        for r in ((10, 11, 12, 13) if a % 2 == 0 else (10, 11)):
            c.put(round(cx + r * math.cos(ang)), round(cy + r * math.sin(ang)), INK)


def draw_low_sun(c):
    """Sunrise / sunset: a striped red sun sitting on the horizon."""
    cx, cy, r = 126, 80, 19
    pts = [(x, y) for (x, y) in disc(cx, cy, r) if y < H]
    for x, y in pts:
        c.put(x, y, RED)
    for x, y in pts:
        if y > cy - 9 and (cy - y) % 4 == 1:
            c.put(x, y, BG)
    c.d.arc([cx - r - 2, cy - r - 2, cx + r + 2, cy + r + 2], 180, 360, fill=BG)


def puffy_cloud(c, cx, cy, w, dark):
    """Cumulus: big puffs side by side (the middle one tallest), a lumpy flat-ish
    bottom, short curls where puffs overlap, and a shaded underside."""
    puffs = [(-0.36, 3, 0.13), (-0.19, 0, 0.18), (0.03, -3, 0.23), (0.24, 0, 0.17), (0.39, 3, 0.11)]
    puffs = [(cx + fx * w, cy + dy, fr * w) for (fx, dy, fr) in puffs]
    bottom = cy + 0.13 * w
    lumps = [(cx + fx * w, bottom - 1, 0.09 * w) for fx in (-0.26, -0.06, 0.14, 0.32)]
    union = set()
    for (x, y, r) in puffs + lumps:
        union |= set(disc(x, y, r))
    union = {(x, y) for (x, y) in union if y <= bottom + 0.06 * w}
    c.blob(union)
    inner = {(x, y) for (x, y) in union
             if all((x + dx, y + dy) in union for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (-1, 1)))}
    top_y = min(y for (_, y) in union)
    bot_y = max(y for (_, y) in union)
    h = bot_y - top_y
    for (x, y) in inner:                          # underside shading
        f = (y - top_y) / h
        lim = (2 if f > 0.6 else 0) + (3 if f > 0.8 else 0) + (3 if dark and f > 0.35 else 0)
        if BAYER[y % 4][x % 4] < lim:
            c.put(x, y, INK)
    seen = set(disc(*puffs[0]))
    for k, (x0, y0, r) in enumerate(puffs[1:] + lumps):
        span = range(115, 175, 3) if k < 4 else range(70, 130, 4)
        for a in span:
            t = math.radians(a)
            p = (round(x0 + r * math.cos(t)), round(y0 - r * math.sin(t)))
            if p in inner and p in seen:
                c.put(p[0], p[1], INK)
        seen |= set(disc(x0, y0, r))


# ---------------------------------------------------------------- ground
def draw_snowdrift(c):
    for x in range(W):
        h = 2 + int(1.5 + 1.5 * math.sin(x / 7.0) + math.sin(x / 3.1))
        top = 79 - h
        for y in range(top + 1, 80):
            c.put(x, y, BG)
        c.put(x, top, INK)


def draw_cobbles(g, rnd):
    """Canvas coordinates (82 rows): grass line at row 78, cobbles below."""
    top = H - 2
    x = 0
    while x < W:
        w = rnd.randrange(4, 8)
        for xx in range(x, min(W, x + w)):
            edge = xx in (x, x + w - 1)
            for y in range(top + 1, top + 5):
                if edge and y in (top + 1, top + 4):
                    continue
                if edge or y in (top + 1, top + 4):
                    g.put(xx, y, INK)
                elif y == top + 3 and BAYER[y % 4][xx % 4] < 8:
                    g.put(xx, y, INK)
                else:
                    g.put(xx, y, BG)
        x += w
    for xx in range(W):
        g.put(xx, top, INK)


def draw_grass(g, season, rnd):
    """Tufts along the grass line (canvas coordinates), drawn on paper only."""
    top = H - 2
    for xx in range(W):
        if rnd.random() < (0.45 if season in ('spring', 'summer') else 0.3):
            h = rnd.randrange(1, 4 if season == 'summer' else 3)
            lean = rnd.choice((-1, 0, 0, 1))
            for k in range(1, h + 1):
                g.put(xx + (lean if k == h else 0), top - k, INK)
    if season == 'spring':
        for xx in range(110, 250, 17):
            g.put(xx, top - 3, RED); g.put(xx, top - 2, INK)
    if season == 'autumn':
        for xx in range(0, W, 7):
            if rnd.random() < 0.5:
                g.put(xx, top - 1, RED); g.put(xx + 1, top - 1, RED)
        for x in range(170, 248, 4):        # fallen leaves under the tree
            if rnd.random() < 0.5:
                g.put(x, top - 2, RED); g.put(x + 1, top - 2, RED)


# ---------------------------------------------------------------- small props
SUNGLASSES = [
    "#####.....######",
    "################",
    "#o###.....#o####",
    ".###.......####.",
]
ZZZ = ["####....", "..#.....", ".#......", "####....", ".....###", "......#.", ".....###"]
CARROT = ["#.#.#", ".###.", "..#..", ".rrr.", ".rrr."]
BOLT = [
    "....####",
    "...rrr#.",
    "..rrr#..",
    ".rrrrrr#",
    "#####rr#",
    "...#rr#.",
    "..#rr#..",
    ".#rr#...",
    "#rrr####",
    "#rrrrrr#",
    "####rr#.",
    "...#r#..",
    "..#r#...",
    "..#r#...",
    ".#r#....",
    ".##.....",
]


def draw_fan(c):
    """A folding paper fan held up by the right paw."""
    cx, cy = 176, 62
    c.d.pieslice([cx - 11, cy - 11, cx + 11, cy + 11], 200, 340, fill=BG, outline=INK)
    for k in range(7):
        a = math.radians(200 + k * 140 / 6)
        c.d.line([cx, cy, round(cx + 11 * math.cos(a)), round(cy + 11 * math.sin(a))], fill=INK)
    for k in range(6):
        a = math.radians(200 + (k + 0.5) * 140 / 6)
        if k % 2 == 0:
            for r in range(5, 10):
                c.put(round(cx + r * math.cos(a)), round(cy + r * math.sin(a)), RED)
    c.d.line([cx - 1, cy, cx - 4, cy + 5], fill=INK)
    c.d.line([cx, cy, cx - 3, cy + 5], fill=INK)


def draw_closed_umbrella(c):
    """Rolled up, leaning on the bunny: rain is on the way."""
    c.d.polygon([(181, 44), (178, 46), (176, 62), (179, 63), (182, 62), (183, 46)], fill=RED, outline=INK)
    c.d.line([179, 47, 178, 61], fill=INK)
    c.d.line([181, 40, 181, 44], fill=INK)
    c.d.line([179, 63, 178, 76], fill=INK)
    c.d.arc([174, 73, 179, 79], 0, 180, fill=INK)
    c.d.line([177, 52, 182, 52], fill=INK)


def bunny_layer(kind):
    c = Canvas()
    c.sprite(bunny(kind), 140, 39)
    return c


# ---------------------------------------------------------------- export
LAYERS = []


def layer(name, c, base=None, mode=0, shift=-2):
    """Store what c adds to base (or all of c), moved up by the ground shift."""
    pts = {}
    for y in range(c.h):
        for x in range(W):
            v = c.get(x, y)
            if base is not None:
                b = base.get(x, y)
                if v == b:
                    continue
                assert v != CLEAR, (name, x, y)
            if v == CLEAR:
                continue
            if 0 <= y + shift < 82:
                pts[(x, y + shift)] = v
    xs = [p[0] for p in pts]
    ys = [p[1] for p in pts]
    x0, x1, y0, y1 = min(xs), max(xs), min(ys), max(ys)
    w, h = x1 - x0 + 1, y1 - y0 + 1
    data = bytearray()
    run_v, run_n = None, 0
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            v = pts.get((x, y), CLEAR)
            if v == run_v and run_n < 64:
                run_n += 1
            else:
                if run_v is not None:
                    data.append((run_v << 6) | (run_n - 1))
                run_v, run_n = v, 1
    data.append((run_v << 6) | (run_n - 1))
    LAYERS.append((name, x0, y0, w, h, bytes(data), mode))


def build():
    # house and its switches
    def house(**k):
        c = Canvas(); draw_house(c, **k); return c
    base = house()
    layer('HOUSE', base)
    layer('HOUSE_LIT', house(lit=True), base)
    layer('HOUSE_SNOW', house(snow=True), base)
    layer('HOUSE_ICICLES', house(icicles=True), base)
    layer('HOUSE_SMOKE', house(smoke=True), base)
    for item in ('pumpkin', 'flowers', 'candle'):
        layer('ITEM_' + item.upper(), house(item=item), base)
    # one tree per season, plus its snow
    for i, season in enumerate(('spring', 'summer', 'autumn', 'winter')):
        def tree(snow):
            c = Canvas(); draw_tree(c, season, snow, random.Random(11 + i)); return c
        t = tree(False)
        layer('TREE_' + season.upper(), t)
        layer('TREE_' + season.upper() + '_SNOW', tree(True), t)
    def lantern(lit=False, snow=False):
        c = Canvas(); draw_lantern(c, lit, snow); return c
    lb = lantern()
    layer('LANTERN', lb)
    layer('LANTERN_LIT', lantern(lit=True), lb)
    layer('LANTERN_SNOW', lantern(snow=True), lb)
    # bunny and its moods
    b = bunny_layer('normal')
    layer('BUNNY', b)
    for kind in ('sleep', 'scared', 'scarf'):
        layer('BUNNY_' + kind.upper(), bunny_layer(kind), b)
    c = Canvas(); c.sprite(SUNGLASSES, 148, 59); layer('SUNGLASSES', c)
    c = Canvas(); c.sprite(ZZZ, 170, 37); layer('ZZZ', c)
    for mode in ('up', 'flip'):
        c = Canvas(); draw_umbrella(c, mode); layer('UMBRELLA_' + mode.upper(), c)
    c = Canvas(); draw_fan(c); layer('FAN', c)
    c = Canvas(); draw_closed_umbrella(c); layer('UMBRELLA_CLOSED', c)
    c = Canvas(); c.sprite(CARROT, 0, 0); layer('CARROT', c, shift=0)
    c = Canvas(); c.sprite(BOLT, 0, 0); layer('BOLT', c, shift=0)
    # sky
    c = Canvas(); draw_day_sun(c); layer('SUN', c)
    c = Canvas(); draw_low_sun(c); layer('LOW_SUN', c)
    for name, w in (('CLOUD_BIG', 52), ('CLOUD_MID', 46)):
        def cloud(dark):
            c = Canvas(); puffy_cloud(c, 60, 30, w, dark); return c
        cl = cloud(False)
        layer(name, cl, shift=0)
        layer(name + '_DARK', cloud(True), cl, shift=0)
    # ground
    c = Canvas(); draw_snowdrift(c); layer('SNOWDRIFT', c)
    g = Canvas(82); draw_cobbles(g, random.Random(5)); layer('COBBLES', g, shift=0)
    for i, season in enumerate(('spring', 'summer', 'autumn', 'winter')):
        g = Canvas(82); draw_grass(g, season, random.Random(21 + i)); layer('GRASS_' + season.upper(), g, shift=0, mode=1)


def emit(path):
    out = ['// Generated by Firmware/tools/pet_art.py from the pet scene drawings. Do not edit.',
           '// Each layer: run-length coded 2-bit pixels, one byte per run:',
           '// bits 7-6 = 0 paper, 1 ink, 2 red, 3 transparent; bits 5-0 = run length - 1.',
           '#pragma once', '#include <stdint.h>', '',
           'typedef struct', '{', '    uint8_t x, y, w, h; // box in the 250 x 82 scene',
           '    uint8_t mode;       // 0 draw over, 1 only on paper', '    uint16_t offset;    // into pet_art_data',
           '} pet_layer_t;', '']
    data = bytearray()
    for i, (name, *_rest) in enumerate(LAYERS):
        out.append('#define ART_%s %d' % (name, i))
    out.append('#define ART_COUNT %d' % len(LAYERS))
    out.append('')
    rows = []
    for (name, x, y, w, h, d, mode) in LAYERS:
        rows.append('    {%d, %d, %d, %d, %d, %d}, // %s, %d bytes' % (x, y, w, h, mode, len(data), name, len(d)))
        data += d
    out.append('static const pet_layer_t pet_layers[ART_COUNT] = {')
    out += rows
    out.append('};')
    out.append('')
    out.append('static const uint8_t pet_art_data[%d] = {' % len(data))
    for i in range(0, len(data), 24):
        out.append('    ' + ', '.join('0x%02x' % b for b in data[i:i + 24]) + ',')
    out.append('};')
    open(path, 'w').write('\n'.join(out) + '\n')
    return len(data)


if __name__ == '__main__':
    build()
    n = emit(sys.argv[1] if len(sys.argv) > 1 else 'pet_art.h')
    for (name, x, y, w, h, d, mode) in LAYERS:
        print('%-22s %3d,%2d %3dx%2d %5d' % (name, x, y, w, h, len(d)))
    print('total', n, 'bytes')
