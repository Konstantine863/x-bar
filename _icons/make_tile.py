"""QS tile icon: plain white 'X-BAR' lettering on transparent background."""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

OUT = Path(r"C:\X-BAR\app\src\main\res\drawable-nodpi\ic_tile_logo.png")
FONT = r"C:\Windows\Fonts\arialbd.ttf"
SIZE = 256


def main() -> None:
    icon = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    draw = ImageDraw.Draw(icon)
    text = "X-BAR"
    size = 78
    while size > 20:
        font = ImageFont.truetype(FONT, size)
        left, top, right, bottom = draw.textbbox((0, 0), text, font=font)
        if right - left <= SIZE - 16:
            break
        size -= 2
    left, top, right, bottom = draw.textbbox((0, 0), text, font=font)
    draw.text(((SIZE - (right - left)) / 2 - left, (SIZE - (bottom - top)) / 2 - top), text, font=font, fill=(255, 255, 255, 255))
    icon.save(OUT)
    print("tile text", OUT.stat().st_size)


if __name__ == "__main__":
    main()
