"""QS tile icon: single-line white 'X-BAR', natural glyphs, negative tracking, autofit to 252 px."""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

OUT = Path(r"C:\X-BAR\app\src\main\res\drawable-nodpi\ic_tile_logo.png")
FONT = r"C:\Windows\Fonts\arialbd.ttf"
SIZE = 256
MARGIN = 2
TARGET = SIZE - 2 * MARGIN  # max ink box: 252x252
TRACK_EM = 0.03  # tracking = advance - 3% em
TEXT = "X-BAR"


def render(size: int) -> Image.Image:
    """Draw TEXT glyph by glyph at `size` px with negative tracking; return ink mask."""
    font = ImageFont.truetype(FONT, size)
    track = -TRACK_EM * size
    pad = size
    canvas = Image.new("L", (size * 7 + 50, size * 3), 0)
    draw = ImageDraw.Draw(canvas)
    pen = 0.0
    for i, ch in enumerate(TEXT):
        draw.text((round(pen), pad), ch, font=font, fill=255)
        if i < len(TEXT) - 1:
            pen += font.getlength(ch) + track
    ink = canvas.crop(canvas.getbbox())
    return ink


def fits(size: int) -> bool:
    ink = render(size)
    return ink.width <= TARGET and ink.height <= TARGET


def main() -> None:
    w100 = render(100).width / 100.0  # natural ink width per px at 3% tracking
    size = int(TARGET / w100) + 10
    while not fits(size):
        size -= 1
    while fits(size + 1):
        size += 1

    ink = render(size)
    assert ink.width <= TARGET and ink.height <= TARGET

    tile = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    white = Image.new("RGBA", ink.size, (255, 255, 255, 255))
    white.putalpha(ink)
    x = (SIZE - ink.width) // 2
    y = (SIZE - ink.height) // 2
    tile.paste(white, (x, y))
    tile.save(OUT)

    bbox = tile.split()[3].getbbox()
    margins = (bbox[0], bbox[1], SIZE - bbox[2], SIZE - bbox[3])
    growth_font = (size / 75.0 - 1) * 100
    print(f"tile text: font={size}px, tracking=-{TRACK_EM * 100:.0f}% em, text='{TEXT}'")
    print(f"  ink={ink.width}x{ink.height}px, alpha bbox={bbox}, margins(l,t,r,b)={margins}")
    print(f"  vs 75px baseline: font {growth_font:+.1f}%, width {ink.width / 237 * 100 - 100:+.1f}%, height {ink.height / 53 * 100 - 100:+.1f}%")
    assert min(margins) >= MARGIN, margins
    assert ink.width <= TARGET and ink.height <= TARGET
    print(f"  saved {OUT.stat().st_size} bytes")


if __name__ == "__main__":
    main()
