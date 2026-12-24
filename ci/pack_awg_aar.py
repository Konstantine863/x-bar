#!/usr/bin/env python3
"""Pack a gomobile AAR as the app's libawg.so without duplicate go.Seq classes."""
from pathlib import Path
import sys
from zipfile import ZIP_DEFLATED, ZipFile

KEEP_ABIS = {"armeabi-v7a", "arm64-v8a", "x86_64"}


def main() -> None:
    if len(sys.argv) != 3:
        raise SystemExit(f"usage: {Path(sys.argv[0]).name} <gomobile.aar> <awg.aar>")
    source, destination = map(Path, sys.argv[1:])
    packed = set()
    # Keep entries forward-slashed: AAR tools reject backslashes from Windows paths.
    with ZipFile(source) as zin, ZipFile(destination, "w", ZIP_DEFLATED, compresslevel=9) as zout:
        for entry in zin.infolist():
            name = entry.filename.replace("\\", "/")
            if name == "classes.jar":
                continue
            if name.startswith("jni/") and name.endswith("/libgojni.so"):
                abi = name.split("/")[1]
                if abi not in KEEP_ABIS:
                    continue
                effect = entry.date_time[:3] + (0, 0, 0)
                zout.writestr("jni/{}/libawg.so".format(abi), zin.read(entry), compress_type=ZIP_DEFLATED, compresslevel=9)
                packed.add(abi)
                continue
            zout.writestr(entry, zin.read(entry))
    missing = KEEP_ABIS - packed
    if missing:
        raise SystemExit("missing native ABI: " + ", ".join(sorted(missing)))
    print(destination, sorted(packed))


if __name__ == "__main__":
    main()
