"""Draws the Play Store's icon and feature graphic from the launcher icon's own shapes.

    python scripts/store_graphics.py

Writes fastlane/metadata/android/en-US/images/icon.png (512 x 512),
featureGraphic.png (1024 x 500) and phoneScreenshots/, the release's pictures
from docs/screens widened to the store's 2:1 at most. The shapes are the ones in
app/src/main/res/drawable/ic_launcher_foreground.xml, in its 200-unit artwork
space; change them there first and here after, or the store and the phone show
two different marks.
"""
import os
import random

from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "fastlane", "metadata", "android", "en-US", "images")
FONT = os.path.join(ROOT, "app", "src", "main", "res", "font")
SUPER = 4  # drawn this many times larger, then reduced, for smooth edges

BACKGROUND = (9, 9, 11)
ACCENT = (79, 127, 196)
TOP = (93, 137, 201)
BOTTOM = (62, 99, 153)
TEXT = (250, 250, 250)
MUTED = (161, 161, 170)

HEAD = [(42, 29), (67, 50), (133, 50), (158, 29), (154, 64), (181, 113), (151, 167), (49, 167), (19, 113), (46, 64)]
FACE = (100, 109, 47)  # the hole: centre and radius
NODES = [(81, 125), (112, 129), (121, 96)]


def mark(size):
    """The mark alone on a transparent square, its 200-unit artwork filling [size]."""
    big = size * SUPER
    k = big / 200.0
    pt = lambda x, y: (x * k, y * k)

    # The head, cut through by the face, filled with the icon's diagonal gradient.
    shape = Image.new("L", (big, big), 0)
    d = ImageDraw.Draw(shape)
    d.polygon([pt(x, y) for x, y in HEAD], fill=255)
    cx, cy, r = FACE
    d.ellipse([pt(cx - r, cy - r), pt(cx + r, cy + r)], fill=0)
    gradient = Image.new("RGB", (big, big))
    pixels = gradient.load()
    span = (181 - 19) ** 2 + (167 - 29) ** 2
    for y in range(big):
        for x in range(big):
            u, v = x / k - 19, y / k - 29
            t = max(0.0, min(1.0, (u * (181 - 19) + v * (167 - 29)) / span))
            pixels[x, y] = tuple(int(a + (b - a) * t) for a, b in zip(TOP, BOTTOM))
    art = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    art.paste(gradient, (0, 0), shape)

    # The three nodes in the face, joined.
    d = ImageDraw.Draw(art)
    d.line([pt(*NODES[0]), pt(*NODES[1]), pt(*NODES[2]), pt(*NODES[0])], fill=ACCENT, width=int(8 * k), joint="curve")
    for x, y in NODES:
        d.ellipse([pt(x - 11, y - 11), pt(x + 11, y + 11)], fill=ACCENT)
    return art.resize((size, size), Image.LANCZOS)


def stars(image, count, seed):
    """A few faint stars, as the app's sky draws them."""
    rnd = random.Random(seed)
    d = ImageDraw.Draw(image)
    w, h = image.size
    for _ in range(count):
        x, y = rnd.random() * w, rnd.random() * h
        level = rnd.randint(50, 140)
        radius = rnd.choice([0.6, 0.8, 1.1]) * SUPER
        d.ellipse([x - radius, y - radius, x + radius, y + radius], fill=(level, level + 10, level + 30))


def icon():
    """512 square, full bleed: the store rounds it itself. Laid out as the adaptive icon lays out its 108 units."""
    size = 512
    image = Image.new("RGB", (size, size), BACKGROUND)
    # In the launcher icon the 200-unit art is scaled by 0.345 into a 108-unit square, from (19.5, 20.2).
    art = int(size * 200 * 0.345 / 108)
    image.paste(mark(art), (int(size * 19.5 / 108), int(size * 20.2 / 108)), mark(art))
    image.save(os.path.join(OUT, "icon.png"))


def feature():
    """1024 x 500: the mark and the wordmark on the app's night sky, nothing the store may crop away at the edges."""
    w, h = 1024, 500
    big = Image.new("RGB", (w * SUPER, h * SUPER), BACKGROUND)
    # The sky's wash, strongest behind the mark.
    wash = Image.new("L", big.size, 0)
    d = ImageDraw.Draw(wash)
    for i in range(60, 0, -1):
        r = i * 9 * SUPER
        d.ellipse([300 * SUPER - r, 250 * SUPER - r, 300 * SUPER + r, 250 * SUPER + r], fill=int(70 * (1 - i / 60)))
    big.paste(Image.new("RGB", big.size, ACCENT), (0, 0), wash.point(lambda v: v // 2))
    stars(big, 140, 7)
    image = big.resize((w, h), Image.LANCZOS)

    m = mark(220)
    image.paste(m, (190, 140), m)
    d = ImageDraw.Draw(image)
    mono = ImageFont.truetype(os.path.join(FONT, "jetbrains_mono.ttf"), 64)
    sans = ImageFont.truetype(os.path.join(FONT, "geist.ttf"), 30)
    x = 450
    # The wordmark is spaced out, as the app's lockup spaces it.
    for letter in "ORKNUX":
        d.text((x, 175), letter, font=mono, fill=TEXT)
        x += mono.getlength(letter) + 12
    d.text((452, 270), "Your agents, in your pocket.", font=sans, fill=MUTED)
    d.text((452, 312), "For self-hosted Orknux.", font=sans, fill=MUTED)
    image.save(os.path.join(OUT, "featureGraphic.png"))


# The store's order: what the app is for first. 1-connect and 6-options say little to somebody deciding.
SCREENS = ["2-chats", "3-chat", "5-plan", "4-voice", "22-channel", "17-issue", "20-task", "10-feeds", "11-article", "13-document", "15-sheet", "7-agents", "8-agent", "9-tools"]


def screenshots():
    """The store refuses a picture whose long side is over twice its short one; a phone's is 2.22. Widened, not cut."""
    folder = os.path.join(OUT, "phoneScreenshots")
    os.makedirs(folder, exist_ok=True)
    for old in os.listdir(folder):
        os.remove(os.path.join(folder, old))
    for index, name in enumerate(SCREENS, 1):
        shot = Image.open(os.path.join(ROOT, "docs", "screens", name + ".png")).convert("RGB")
        w, h = shot.size
        wide = max(w, (h + 1) // 2)
        canvas = Image.new("RGB", (wide, h), BACKGROUND)
        canvas.paste(shot, ((wide - w) // 2, 0))
        canvas.save(os.path.join(folder, f"{index}-{name.split('-', 1)[1]}.png"))


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    icon()
    feature()
    screenshots()
    print("wrote", OUT)
