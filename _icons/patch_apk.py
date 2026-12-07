"""Быстрая замена иконки плитки в готовом APK: res/b1.png -> новый PNG."""
import zipfile, shutil, sys

src = r"C:\X-BAR\dist\X-BAR-1.0.3.apk"
dst = r"C:\X-BAR\dist\X-BAR-1.0.3-tile.apk"
new_png = r"C:\X-BAR\app\src\main\res\drawable-nodpi\ic_tile_logo.png"
TARGET = "res/b1.png"

with open(new_png, "rb") as f:
    data = f.read()

zin = zipfile.ZipFile(src)
info = zin.getinfo(TARGET)
print("orig", TARGET, info.file_size, "compress_type", info.compress_type, "new", len(data))

with zipfile.ZipFile(dst, "w") as zout:
    for item in zin.infolist():
        if item.filename == TARGET:
            ni = zipfile.ZipInfo(TARGET, date_time=item.date_time)
            ni.compress_type = item.compress_type
            ni.external_attr = item.external_attr
            zout.writestr(ni, data)
        else:
            zout.writestr(item, zin.read(item.filename))
zin.close()
print("saved", dst)
