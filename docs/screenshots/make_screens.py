"""Генерация нейтральных мокапов для README (XRAY client).

Рисует 6 картинок 760x1520 в стиле приложения: тёмный фон, фиолетовый акцент,
скруглённые карточки. Никаких реальных провайдеров и доменов.
"""
from PIL import Image, ImageDraw, ImageFont
import os

W, H = 760, 1520
BG = (15, 14, 23)
BG2 = (27, 22, 45)
CARD = (27, 24, 40)
CARD2 = (34, 29, 50)
STROKE = (44, 38, 64)
ACCENT = (139, 92, 246)
ACCENT2 = (192, 132, 252)
TEXT = (232, 230, 240)
MUTED = (169, 163, 189)
DIM = (120, 114, 140)
GREEN = (61, 220, 132)
RED = (239, 68, 68)
AMBER = (245, 190, 80)

F = "C:/Windows/Fonts/"
def font(name, size):
    try:
        return ImageFont.truetype(F + name, size)
    except Exception:
        return ImageFont.load_default()

REG = lambda s: font("segoeui.ttf", s)
BOLD = lambda s: font("segoeuib.ttf", s)
MONO = lambda s: font("consola.ttf", s)


def grad(w, h, c1, c2):
    img = Image.new("RGB", (1, h))
    d = ImageDraw.Draw(img)
    for y in range(h):
        t = y / max(1, h - 1)
        d.point((0, y), tuple(int(c1[i] + (c2[i] - c1[i]) * t) for i in range(3)))
    return img.resize((w, h))


def base(with_status=True):
    img = Image.new("RGB", (W, H), BG)
    # мягкое свечение сверху
    glow = grad(W, 420, (46, 28, 88), BG)
    img.paste(glow, (0, 0))
    d = ImageDraw.Draw(img)
    # редкие «звёзды»
    for i, (x, y) in enumerate([(60, 300), (700, 260), (120, 980), (655, 1180),
                                (90, 660), (690, 760), (300, 1420), (520, 1420)]):
        r = 2 if i % 2 else 3
        d.ellipse([x - r, y - r, x + r, y + r], fill=(58, 50, 84))
    if with_status:
        d.text((34, 40), "12:03", font=BOLD(26), fill=TEXT)
        d.text((W - 210, 42), "VPN", font=BOLD(20), fill=ACCENT2)
        d.ellipse([W - 174, 49, W - 160, 63], fill=GREEN)
        d.rounded_rectangle([W - 130, 44, W - 82, 66], 5, outline=TEXT, width=2)
        d.rectangle([W - 128, 46, W - 104, 64], fill=TEXT)
    return img, d


def card(d, box, r=26, fill=CARD, outline=STROKE, width=1):
    d.rounded_rectangle(box, r, fill=fill, outline=outline, width=width)


def button(img, box, text, fnt=None, c1=ACCENT, c2=ACCENT2, color=(255, 255, 255), r=40):
    w = box[2] - box[0]
    h = box[3] - box[1]
    g = grad(w, h, c1, c2).convert("RGBA")
    mask = Image.new("L", (w, h), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, w - 1, h - 1], r, fill=255)
    img.paste(g, (box[0], box[1]), mask)
    d = ImageDraw.Draw(img)
    f = fnt or BOLD(30)
    tw = d.textlength(text, font=f)
    d.text((box[0] + (w - tw) / 2, box[1] + (h - f.size) / 2 - 4), text, font=f, fill=color)
    return d


def toggle(d, x, y, on=True, w=66, h=34):
    fill = ACCENT if on else (58, 54, 72)
    d.rounded_rectangle([x, y, x + w, y + h], h // 2, fill=fill)
    cx = x + w - h // 2 if on else x + h // 2
    d.ellipse([cx - 13, y + 4, cx + 13, y + h - 4], fill=(255, 255, 255) if on else (120, 114, 140))


def dot(d, x, y, color=GREEN, r=7):
    d.ellipse([x - r, y - r, x + r, y + r], fill=color)


def status_chip(d, x, y, ping_ms, width=150):
    # пилюля «Пинг» + значение
    d.rounded_rectangle([x, y, x + 76, y + 40], 20, fill=CARD2, outline=STROKE)
    tw = d.textlength("Пинг", font=REG(20))
    d.text((x + (76 - tw) / 2, y + 10), "Пинг", font=REG(20), fill=ACCENT2)
    col = GREEN if ping_ms < 120 else (AMBER if ping_ms < 300 else RED)
    d.text((x + 92, y + 8), f"{ping_ms} мс", font=BOLD(24), fill=col)


def screen_main():
    img, d = base()
    button(img, (40, 90, W - 40, 182), "Подключиться")
    d = ImageDraw.Draw(img)

    card(d, (30, 198, W - 30, 300))
    d.text((56, 214), "Provider", font=BOLD(32), fill=TEXT)
    d.text((56, 258), "обновлено 12:03 · 1 ч", font=REG(19), fill=MUTED)
    for i, gl in enumerate(["speed", "refresh", "pin", "more"]):
        cx = W - 300 + i * 66
        d.ellipse([cx, 214, cx + 56, 270], fill=CARD2, outline=STROKE)
        if gl == "more":
            for k in range(3):
                d.ellipse([cx + 26, 232 + k * 10, cx + 30, 236 + k * 10], fill=MUTED)
        elif gl == "pin":
            d.rectangle([cx + 22, 226, cx + 34, 250], fill=MUTED)
            d.rectangle([cx + 16, 250, cx + 40, 256], fill=MUTED)
        elif gl == "refresh":
            d.arc([cx + 16, 228, cx + 40, 252], 30, 300, fill=MUTED, width=3)
        else:
            d.arc([cx + 14, 230, cx + 42, 254], 200, 340, fill=MUTED, width=3)

    # строка активного подключения
    card(d, (40, 316, W - 40, 372), r=18, fill=(38, 33, 56))
    dot(d, 66, 344)
    d.text((88, 330), "Подключение: Group 1", font=REG(21), fill=MUTED)
    status_chip(d, W - 262, 324, 42)

    # группы
    groups = [("Group 1", "Auto · лучший сервер", "42 мс", True),
              ("Group 2", "Ручной выбор", "51 мс", False),
              ("Group 3", "Ручной выбор", "78 мс", False),
              ("Group 4", "Ручной выбор", "146 мс", False),
              ("Group 5", "Ручной выбор", "—", False)]
    y = 396
    for name, sub, ping, active in groups:
        h = 112
        d.rounded_rectangle([30, y, W - 30, y + h], 22,
                            fill=(38, 33, 56) if active else None,
                            outline=None if active else STROKE, width=1)
        d.text((56, y + 22), name, font=BOLD(27), fill=ACCENT2 if active else TEXT)
        d.text((56, y + 62), sub, font=REG(19), fill=MUTED if not active else (150, 140, 180))
        if ping.endswith("мс"):
            num = int(ping.split()[0])
            col = GREEN if num < 120 else (AMBER if num < 300 else RED)
        else:
            col = DIM
        tw = d.textlength(ping, font=BOLD(21))
        d.text((W - 66 - tw, y + 42), ping, font=BOLD(21), fill=col)
        if active:
            dot(d, W - 96 - tw, y + 54, r=6)
        y += h + 10
    img.save(os.path.join(OUT, "main.png"))


def screen_providers():
    img, d = base()
    d.text((40, 120), "Провайдеры", font=BOLD(40), fill=TEXT)
    d.text((40, 176), "Трафик и действия", font=REG(22), fill=MUTED)
    y = 250
    items = [("Provider A", "12,4 ГБ из 100 ГБ", 0.124, "Подписка", True),
             ("Provider B", "38,7 ГБ из ∞", 0.38, "Подписка", True),
             ("Provider C", "истекла 3 дня назад", 1.0, "Истекла", False)]
    for name, sub, frac, state, ok in items:
        card(d, (30, y, W - 30, y + 190))
        d.text((56, y + 26), name, font=BOLD(30), fill=TEXT)
        d.text((56, y + 70), sub, font=REG(21), fill=MUTED)
        # полоса трафика
        d.rounded_rectangle([56, y + 116, W - 170, y + 128], 6, fill=(52, 46, 70))
        wpx = int((W - 226) * min(1.0, frac))
        d.rounded_rectangle([56, y + 116, 56 + max(6, wpx), y + 128], 6,
                            fill=(ACCENT if ok else RED))
        d.text((W - 150, y + 22), state, font=REG(19), fill=(GREEN if ok else RED))
        for k in range(3):
            d.ellipse([W - 62, y + 86 + k * 10, W - 58, y + 90 + k * 10], fill=MUTED)
        y += 210
    img.save(os.path.join(OUT, "providers.png"))


def screen_config():
    img, d = base()
    d.rounded_rectangle([30, 120, W - 30, H - 80], 34, fill=(24, 21, 34), outline=STROKE)
    d.text((60, 156), "Конфиг подключения", font=BOLD(34), fill=TEXT)
    d.text((60, 204), "Group 1 · 24 узла · 18 342 символа", font=REG(20), fill=MUTED)
    d.rounded_rectangle([W - 130, 156, W - 60, 200], 18, fill=CARD2, outline=STROKE)
    d.text((W - 118, 166), "JSON", font=BOLD(20), fill=ACCENT2)

    body = [
        '{',
        '  "log": { "loglevel": "warning" },',
        '  "inbounds": [{',
        '    "tag": "socks-in", "port": 10808,',
        '    "protocol": "socks", "listen": "127.0.0.1"',
        '  }],',
        '  "outbounds": [{',
        '    "tag": "proxy", "protocol": "vless",',
        '    "settings": { "vnext": [{',
        '      "address": "node.example.com", "port": 443,',
        '      "users": [{ "id": "0000-1111-2222" }]',
        '    }] },',
        '    "streamSettings": {',
        '      "network": "xhttp",',
        '      "security": "tls"',
        '    }',
        '  }],',
        '  "routing": { "rules": [{ "outboundTag": "proxy" }] }',
        '}',
    ]
    d.rounded_rectangle([56, 260, W - 56, H - 250], 20, fill=(18, 16, 26), outline=STROKE)
    f = MONO(17)
    yy = 286
    for line in body:
        d.text((76, yy), line, font=f, fill=(198, 210, 230))
        yy += 30
    # кнопки
    d.rounded_rectangle([56, H - 220, 250, H - 160], 30, outline=STROKE, width=2)
    d.text((86, H - 205), "Копировать", font=REG(20), fill=ACCENT2)
    d.rounded_rectangle([276, H - 220, 470, H - 160], 30, outline=STROKE, width=2)
    d.text((312, H - 205), "Поделиться", font=REG(20), fill=ACCENT2)
    d.rounded_rectangle([496, H - 220, W - 56, H - 160], 30, fill=CARD2)
    d.text((548, H - 205), "Закрыть", font=REG(20), fill=TEXT)
    img.save(os.path.join(OUT, "node-config.png"))


def screen_tunnel():
    img, d = base()
    d.text((40, 84), "Настройки", font=BOLD(38), fill=TEXT)
    d.text((40, 160), "Туннель", font=BOLD(30), fill=ACCENT2)

    rows = [
        ("Маршрутизация", "Правила Proxy / Direct / Block", "chev"),
        ("Прокси для приложений", "Выкл · все приложения", "chev"),
        ("Использовать Mux", "TCP 8 · XUDP 8 · QUIC skip", "on"),
        ("Фрагментирование", "Дробить TLS-хендшейк", "off"),
        ("Inbounds", "SOCKS 10808 · HTTP выкл", "chev"),
        ("Разрешить подключения из LAN", "Другие устройства через этот телефон", "off"),
    ]
    y = 220
    card(d, (30, y, W - 30, y + len(rows) * 120 + 10), r=28)
    for name, sub, kind in rows:
        d.text((56, y + 28), name, font=REG(24), fill=TEXT)
        d.text((56, y + 68), sub, font=REG(18), fill=MUTED)
        if kind == "on":
            toggle(d, W - 116, y + 38, True)
        elif kind == "off":
            toggle(d, W - 116, y + 38, False)
        else:
            d.text((W - 60, y + 36), "›", font=BOLD(30), fill=MUTED)
        if kind != rows[-1][2]:
            d.line([(56, y + 118), (W - 56, y + 118)], fill=(38, 33, 52))
        y += 120
    img.save(os.path.join(OUT, "tunnel-settings.png"))


def screen_quick():
    img, d = base(with_status=False)
    # панель быстрых настроек
    d.text((40, 30), "12:03  Пн, 7 дек", font=BOLD(24), fill=TEXT)
    tiles = [("Wi-Fi", True), ("Bluetooth", False), ("XRAY client", True), ("Фонарик", False)]
    x = 40
    for name, on in tiles:
        fill = ACCENT if on else (40, 36, 54)
        d.rounded_rectangle([x, 86, x + 160, 226], 40, fill=fill)
        d.ellipse([x + 22, 108, x + 62, 148], fill=(255, 255, 255) if on else MUTED)
        d.text((x + 22, 176), name, font=REG(19), fill=TEXT if on else MUTED)
        x += 176

    # уведомление
    card(d, (30, 290, W - 30, 760), r=30, fill=(24, 21, 34))
    d.ellipse([56, 320, 108, 372], fill=(30, 26, 42))
    d.text((66, 330), "X", font=BOLD(28), fill=ACCENT2)
    d.text((124, 326), "XRAY client", font=REG(20), fill=MUTED)
    d.text((56, 392), "Group 1", font=BOLD(26), fill=TEXT)
    d.text((56, 436), "Подключение: Group 1", font=REG(20), fill=MUTED)
    rows = [("IP", "203.0.113.24"), ("Скорость", "1,2 МБ/с ↑ · 8,4 МБ/с ↓"),
            ("Передано", "215 МБ ↑ · 3,1 ГБ ↓"), ("Время", "01:42:07")]
    yy = 480
    for k, v in rows:
        d.text((56, yy), k + ":", font=REG(20), fill=MUTED)
        d.text((190, yy), v, font=REG(20), fill=TEXT)
        yy += 48
    for i, label in enumerate(["ОТКЛЮЧИТЬ", "ПЕРЕПОДКЛЮЧИТЬ", "ПИНГ"]):
        bx = 56 + i * 220
        d.text((bx, 700), label, font=BOLD(18), fill=ACCENT2)
    img.save(os.path.join(OUT, "quick-settings.png"))


def screen_widget():
    img = Image.new("RGB", (760, 760), BG)
    d = ImageDraw.Draw(img)
    glow = grad(760, 320, (44, 28, 84), BG)
    img.paste(glow, (0, 0))
    d = ImageDraw.Draw(img)
    card(d, (30, 30, W - 30, 330), r=36, fill=(28, 24, 44))
    d.text((56, 56), "XRAY client", font=REG(20), fill=MUTED)
    dot(d, 62, 104)
    d.text((82, 88), "Group 1", font=BOLD(26), fill=TEXT)
    d.text((56, 140), "1,2 МБ/с ↑ · 8,4 МБ/с ↓", font=REG(22), fill=TEXT)
    d.text((56, 184), "Подключено · 01:42", font=REG(20), fill=GREEN)
    d.rounded_rectangle([56, 236, 300, 296], 30, fill=(46, 40, 66))
    d.text((104, 250), "Отключить", font=REG(20), fill=ACCENT2)
    d.rounded_rectangle([320, 236, 480, 296], 30, outline=STROKE, width=2)
    d.text((362, 250), "Пинг", font=REG(20), fill=ACCENT2)
    d.text((56, 380), "Быстрые действия", font=REG(20), fill=MUTED)
    for i, (lbl, on) in enumerate([("VPN", True), ("Mux", True), ("TUN", True)]):
        x = 56 + i * 220
        card(d, (x, 420, x + 190, 520), r=24, fill=(30, 26, 44))
        d.text((x + 20, 444), lbl, font=BOLD(22), fill=TEXT)
        toggle(d, x + 104, 470, on, 60, 30)
    img.save(os.path.join(OUT, "widget.png"))


if __name__ == "__main__":
    OUT = os.path.dirname(os.path.abspath(__file__))
    screen_main()
    screen_providers()
    screen_config()
    screen_tunnel()
    screen_quick()
    screen_widget()
    print("ok")
