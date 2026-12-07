"""Launcher icons: the logo circle fills the whole icon, no margins, centered."""
from pathlib import Path

from PIL import Image

SRC = Path(r"C:\X-BAR\icon x-bar.png")
RES = Path(r"C:\X-BAR\app\src\main\res")

# The source is a transparent PNG with faint alpha noise (alpha 1..4) across the
# whole frame; without a floor that noise drags the bbox to the frame edge and
# the logo ends up bottom-aligned inside its square.
ALPHA_FLOOR = 16


def load_logo() -> Image.Image:
    """Logo cropped strictly to the circle's bounding box (no padding)."""
    im = Image.open(SRC).convert("RGBA")
    px = im.load()
    for y in range(im.height):
        for x in range(im.width):
            r, g, b, a = px[x, y]
            if a and r > 245 and g > 245 and b > 245:
                px[x, y] = (r, g, b, 0)
    solid = im.split()[3].point(lambda v: 255 if v > ALPHA_FLOOR else 0)
    return im.crop(solid.getbbox())


def fill(img: Image.Image, size: int) -> Image.Image:
    """Stretch the bbox crop to the whole square: circle touches all 4 edges."""
    return img.resize((size, size), Image.LANCZOS)


def check(path: Path, size: int) -> None:
    box = Image.open(path).split()[3].getbbox()
    ok = box is not None and all(abs(a - b) <= 1 for a, b in zip(box, (0, 0, size, size)))
    print(f"{path.relative_to(RES)}: alpha bbox={box}, expected=(0, 0, {size}, {size}) -> {'OK' if ok else 'FAIL'}")
    if not ok:
        raise SystemExit(1)


def main() -> None:
    logo = load_logo()
    print(f"source crop: {logo.size[0]}x{logo.size[1]}")
    for folder, size in (
        ("mipmap-mdpi", 48),
        ("mipmap-hdpi", 72),
        ("mipmap-xhdpi", 96),
        ("mipmap-xxhdpi", 144),
        ("mipmap-xxxhdpi", 192),
    ):
        out = fill(logo, size)
        out.save(RES / folder / "ic_launcher.png")
        out.save(RES / folder / "ic_launcher_round.png")
        check(RES / folder / "ic_launcher.png", size)

    fg_size = 432
    fg = fill(logo, fg_size)
    fg.save(RES / "drawable-nodpi" / "launcher_logo_fg.png")
    check(RES / "drawable-nodpi" / "launcher_logo_fg.png", fg_size)


if __name__ == "__main__":
    main()
