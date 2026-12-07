"""Generate launcher icons from 'icon x-bar.png'."""
from pathlib import Path

from PIL import Image, ImageDraw

SRC = Path(r"C:\XRAY-client\icon x-bar.png")
RES = Path(r"C:\XRAY-client\app\src\main\res")


def load_logo() -> Image.Image:
    im = Image.open(SRC).convert("RGBA")
    px = im.load()
    w, h = im.size
    opaque = all(px[x, y][3] == 255 for x, y in ((0, 0), (w - 1, 0), (0, h - 1)))
    if opaque:
        # белый фон -> прозрачный
        for y in range(h):
            for x in range(w):
                r, g, b, a = px[x, y]
                if r > 245 and g > 245 and b > 245:
                    px[x, y] = (r, g, b, 0)
    box = im.split()[3].getbbox()
    im = im.crop(box)
    side = max(im.size)
    canvas = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    canvas.paste(im, ((side - im.width) // 2, (side - im.height) // 2), im)
    return canvas


def circular(im: Image.Image) -> Image.Image:
    mask = Image.new("L", im.size, 0)
    ImageDraw.Draw(mask).ellipse((0, 0, im.width - 1, im.height - 1), fill=255)
    out = im.copy()
    out.putalpha(Image.composite(im.split()[3], Image.new("L", im.size, 0), mask))
    return out


def main() -> None:
    logo = load_logo()
    logo = circular(logo)

    for folder, size in (
        ("mipmap-mdpi", 48),
        ("mipmap-hdpi", 72),
        ("mipmap-xhdpi", 96),
        ("mipmap-xxhdpi", 144),
        ("mipmap-xxxhdpi", 192),
    ):
        out = logo.resize((size, size), Image.LANCZOS)
        target = RES / folder / "ic_launcher.png"
        out.save(target)
        out.save(RES / folder / "ic_launcher_round.png")
        print(folder, size, target.stat().st_size)

    # adaptive foreground: 108dp canvas, logo ~66 %
    fg_side = 432
    inner = int(fg_side * 0.66)
    fg = Image.new("RGBA", (fg_side, fg_side), (0, 0, 0, 0))
    fg.paste(logo.resize((inner, inner), Image.LANCZOS), ((fg_side - inner) // 2,) * 2, logo.resize((inner, inner), Image.LANCZOS))
    fg.save(RES / "drawable-nodpi" / "launcher_logo_fg.png")
    print("foreground", (RES / "drawable-nodpi" / "launcher_logo_fg.png").stat().st_size)


if __name__ == "__main__":
    main()
