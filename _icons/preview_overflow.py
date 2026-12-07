"""Превью плитки: текст не сжат, вылезает за край, 3 увеличения по +25%."""
from PIL import Image, ImageDraw, ImageFont
import os

OUT = r"C:\X-BAR\_screens\tile_overflow.png"
FONT = r"C:\Windows\Fonts\ariblk.ttf"
if not os.path.exists(FONT):
    FONT = r"C:\Windows\Fonts\arialbd.ttf"

TILE = 320           # размер плитки в пикселях превью
GAP = 40
BASE = 82            # кегль, который сейчас в приложении (в px при полотне 256)
K = TILE / 256.0     # пересчёт кегля на размер превью

variants = [("сейчас", BASE), ("+25%", round(BASE * 1.25)), ("+56%", round(BASE * 1.25 ** 2)), ("+95%", round(BASE * 1.25 ** 3))]
W = len(variants) * TILE + (len(variants) + 1) * GAP
H = TILE + 110
img = Image.new("RGB", (W, H), (24, 24, 26))
d = ImageDraw.Draw(img)
label_font = ImageFont.truetype(FONT, 17)

for i, (title, size) in enumerate(variants):
    x = GAP + i * (TILE + GAP)
    y = 30
    # кнопка плитки
    d.rounded_rectangle([x, y, x + TILE, y + TILE], TILE // 2, fill=(42, 42, 45))
    layer = Image.new("RGBA", (TILE, TILE), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    f = ImageFont.truetype(FONT, max(8, round(size * K)))
    tw = ld.textlength("X-BAR", font=f)
    bbox = f.getbbox("X-BAR")
    th = bbox[3] - bbox[1]
    ld.text(((TILE - tw) / 2, (TILE - th) / 2 - bbox[1]), "X-BAR", font=f, fill=(255, 255, 255, 255))
    # обрезка по кругу (как делает SystemUI)
    mask = Image.new("L", (TILE, TILE), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, TILE - 1, TILE - 1], fill=255)
    layer.putalpha(Image.composite(layer.getchannel("A"), Image.new("L", (TILE, TILE), 0), mask))
    img.paste(layer, (x, y), layer)
    d.text((x + 4, y + TILE + 12), f"{title}: кегль {size} px", font=label_font, fill=(210, 210, 215))
    d.text((x + 4, y + TILE + 36), f"ширина текста {round(tw)} px из {TILE}", font=label_font, fill=(140, 140, 148))

d.text((GAP, 8), "X-BAR — плитка: текст одной строкой, без сжатия, выходит за края", font=ImageFont.truetype(FONT, 19), fill=(235, 235, 240))
img.save(OUT)
print("saved", OUT, img.size)
