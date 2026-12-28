"""Generate the QingPing extension icons without external design files.

Requires Pillow. Run from the repository root:
    python scripts/generate_icons.py
"""

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "apps" / "extension" / "public" / "icons"
ANDROID_MIPMAP = ROOT / "apps" / "android" / "app" / "src" / "main" / "res"
SIZE = 512


def rounded_mask(size: int, radius: int) -> Image.Image:
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, size - 1, size - 1), radius=radius, fill=255)
    return mask


def mix(a: tuple[int, int, int], b: tuple[int, int, int], t: float) -> tuple[int, int, int]:
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


def make_master() -> Image.Image:
    top = (37, 124, 103)
    bottom = (16, 58, 50)
    image = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    pixels = image.load()
    for y in range(SIZE):
        for x in range(SIZE):
            t = min(1.0, max(0.0, (x * 0.35 + y) / (SIZE * 1.35)))
            pixels[x, y] = (*mix(top, bottom, t), 255)
    image.putalpha(rounded_mask(SIZE, 116))
    draw = ImageDraw.Draw(image)

    # Soft decorative rings in the top-right corner.
    draw.ellipse((330, -120, 650, 200), outline=(52, 136, 115, 255), width=10)
    draw.ellipse((378, -72, 602, 152), outline=(46, 124, 105, 255), width=6)

    # A feed card with two lines, then a gold "clear" badge.
    card = (108, 132, 404, 390)
    draw.rounded_rectangle(card, radius=52, fill=(255, 253, 247, 255))
    draw.rounded_rectangle((156, 192, 336, 226), radius=17, fill=(30, 107, 92, 255))
    draw.rounded_rectangle((156, 252, 356, 286), radius=17, fill=(30, 107, 92, 255))
    draw.rounded_rectangle((156, 312, 264, 342), radius=15, fill=(159, 191, 181, 255))

    # Gold badge with a horizontal bar: "remove from the screen".
    draw.ellipse((310, 278, 454, 422), fill=(226, 181, 106, 255), outline=(18, 62, 53, 255), width=13)
    draw.rounded_rectangle((346, 339, 418, 361), radius=11, fill=(20, 66, 56, 255))

    # Small gold dot balances the composition.
    draw.ellipse((132, 346, 164, 378), fill=(226, 181, 106, 255))
    return image


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    master = make_master()
    for size in (16, 32, 48, 128):
        icon = master.resize((size, size), Image.Resampling.LANCZOS)
        icon.save(OUT / f"icon{size}.png")
    master.save(OUT / "icon512.png")

    circle = Image.new("L", (SIZE, SIZE), 0)
    ImageDraw.Draw(circle).ellipse((0, 0, SIZE - 1, SIZE - 1), fill=255)
    round_master = master.copy()
    round_master.putalpha(circle)
    densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for density, size in densities.items():
        target = ANDROID_MIPMAP / f"mipmap-{density}"
        target.mkdir(parents=True, exist_ok=True)
        master.resize((size, size), Image.Resampling.LANCZOS).save(target / "ic_launcher.png")
        round_master.resize((size, size), Image.Resampling.LANCZOS).save(target / "ic_launcher_round.png")
    print(f"wrote extension icons to {OUT}")
    print(f"wrote Android mipmaps under {ANDROID_MIPMAP}")


if __name__ == "__main__":
    main()
