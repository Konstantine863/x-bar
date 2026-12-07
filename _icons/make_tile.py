"""Monochrome QS tile icon from the X-BAR logo (white strokes, transparent bg)."""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

SRC = Path(r"C:\X-BAR\icon x-bar.png")
OUT = Path(r"C:\X-BAR\app\src\main\res\drawable-nodpi\ic_tile_logo.png")

INK_MAX = 150
SIZE = 256


def main() -> None:
    im = Image.open(SRC).convert("RGBA")
    # белый фон -> прозрачный
    px = im.load()
    for y in range(im.height):
        for x in range(im.width):
            r, g, b, a = px[x, y]
            if a and r > 245 and g > 245 and b > 245:
                px[x, y] = (r, g, b, 0)

    box = im.split()[3].getbbox()
    im = im.crop(box)
    side = max(im.size)
    square = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    square.paste(im, ((side - im.width) // 2, (side - im.height) // 2), im)

    # круг
    mask_circle = Image.new("L", square.size, 0)
    ImageDraw.Draw(mask_circle).ellipse((0, 0, side - 1, side - 1), fill=255)
    alpha = Image.composite(square.split()[3], Image.new("L", square.size, 0), mask_circle)

    grey = square.convert("L")
    mask = grey.point(lambda v: 255 if v < INK_MAX else 0)
    mask = mask.filter(ImageFilter.MaxFilter(3))
    mask = Image.composite(mask, Image.new("L", square.size, 0), mask_circle)

    icon = Image.new("RGBA", square.size, (255, 255, 255, 0))
    icon.putalpha(mask)

    small = icon.resize((SIZE, SIZE), Image.LANCZOS)
    glow = small.filter(ImageFilter.GaussianBlur(1))
    out = Image.new("RGBA", small.size, (255, 255, 255, 0))
    out = Image.alpha_composite(out, glow)
    out = Image.alpha_composite(out, small)
    out.save(OUT)
    print("tile icon", OUT.stat().st_size)


if __name__ == "__main__":
    main()
