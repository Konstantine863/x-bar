"""Плитка: «X-BAR» одной строкой, кегль 102 px (как вариант «+25 %»), вылезает за край."""
from PIL import Image, ImageDraw, ImageFont

OUT = r"C:\X-BAR\app\src\main\res\drawable-nodpi\ic_tile_logo.png"
FONT = r"C:\Windows\Fonts\ariblk.ttf"
SIZE = 102          # кегль в px при полотне 256
W = H = 256

img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
d = ImageDraw.Draw(img)
f = ImageFont.truetype(FONT, SIZE)
text = "X-BAR"
tw = d.textlength(text, font=f)
bbox = f.getbbox(text)
th = bbox[3] - bbox[1]
# центр по глифам; по ширине текст намеренно выходит за полотно
x = (W - tw) / 2
y = (H - th) / 2 - bbox[1]
d.text((x, y), text, font=f, fill=(255, 255, 255, 255))

img.save(OUT)
print(f"saved {OUT} {img.size} font={SIZE} text={round(tw)}x{th} x={round(x)}")
