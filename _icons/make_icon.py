"""Launcher icons: exactly the provided logo (white background removed, no extra drawing)."""
from pathlib import Path

from PIL import Image

SRC = Path(r"C:\X-BAR\icon x-bar.png")
RES = Path(r"C:\X-BAR\app\src\main\res")


def load_logo() -> Image.Image:
    im = Image.open(SRC).convert("RGBA")
    px = im.load()
    for y in range(im.height):
        for x in range(im.width):
            r, g, b, a = px[x, y]
            if a and r > 245 and g > 245 and b > 245:
                px[x, y] = (r, g, b, 0)
    box = im.split()[3].getbbox()
    im = im.crop(box)
    side = max(im.size)
    canvas = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    canvas.paste(im, ((side - im.width) // 2, (side - im.height) // 2), im)
    return canvas


def main() -> None:
    logo = load_logo()
    for folder, size in (
        ("mipmap-mdpi", 48),
        ("mipmap-hdpi", 72),
        ("mipmap-xhdpi", 96),
        ("mipmap-xxhdpi", 144),
        ("mipmap-xxxhdpi", 192),
    ):
        out = logo.resize((size, size), Image.LANCZOS)
        out.save(RES / folder / "ic_launcher.png")
        out.save(RES / folder / "ic_launcher_round.png")

    fg_side = 432
    inner = int(fg_side * 0.66)
    scaled = logo.resize((inner, inner), Image.LANCZOS)
    fg = Image.new("RGBA", (fg_side, fg_side), (0, 0, 0, 0))
    fg.paste(scaled, ((fg_side - inner) // 2, (fg_side - inner) // 2), scaled)
    fg.save(RES / "drawable-nodpi" / "launcher_logo_fg.png")
    print("ok")


if __name__ == "__main__":
    main()
