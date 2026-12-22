"""Extract only the two official ARMSX3 native libraries and required overlay resources."""
from hashlib import sha256
from pathlib import Path
import sys
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

root = Path(__file__).resolve().parents[2]
apk = Path(sys.argv[1])
if sha256(apk.read_bytes()).hexdigest() != "63556c42c8f0f9c77e382449282339d658e898752ef1f65574c7098c3890586f":
    sys.exit("Expected official ARMSX3-1.8.2-legacy-armv8.1-sdk30.apk")
abi = "arm64-v8a"
dest = root / "output/ARMSX3"
dest.mkdir(parents=True, exist_ok=True)
# The server requires this suffix for all Android core archives. The native members retain their names.
archive = Path(__file__).parent / "build" / abi / "armsx3_native_libretro_android.so.zip"
archive.parent.mkdir(exist_ok=True, parents=True)
def add(name, data):
    out.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED, compresslevel=6)

with ZipFile(apk) as source, ZipFile(archive, "w") as out:
    for name in ("libarmsx3-core.so", "libarmsx3-jni.so"):
        data = source.read(f"lib/{abi}/{name}")
        (dest / name).write_bytes(data)
        add(name, data)
    for name in sorted(source.namelist()):
        if name.startswith("assets/Icons/ui/") and name.endswith(".png"):
            add(name[len("assets/"):], source.read(name))
    add("source/LICENSE", (root / "app/src/main/assets/licenses/armsx3-GPL.txt").read_bytes())
    add("source/README.txt", b"ARMSX3 1.8.2, Android legacy ARMv8.1 SDK30, unmodified core and JNI.\n"
        b"Source and build instructions: https://github.com/ARMSX2/ARMSX3/tree/6e2d86b9efcfe60fbea345ced7c42441883f01c8\n"
        b"Release: https://github.com/ARMSX2/ARMSX3/releases/tag/1.8.2\n")
print(archive, archive.stat().st_size, sha256(archive.read_bytes()).hexdigest())
