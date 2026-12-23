#!/usr/bin/env python3
"""Compare two APKs apart from their APK Signing Block (the check `apksigcopier compare` makes).

Usage: scripts/apkcompare.py PUBLISHED.apk LOCAL.apk
Exit 0 when the APKs are identical once the signing block is removed (either may be unsigned), 1 when they differ
(the differing ZIP entries are listed), 2 on bad input. Standard library only.
"""
import struct
import sys
import zipfile

MAGIC = b"APK Sig Block 42"


def unsigned(data: bytes) -> bytes:
    eocd = data.rfind(b"PK\x05\x06", max(0, len(data) - 65_557))
    if eocd < 0:
        raise ValueError("not a ZIP file")
    cd = struct.unpack_from("<I", data, eocd + 16)[0]
    if data[cd - 16:cd] != MAGIC:
        return data  # no signing block
    size = struct.unpack_from("<Q", data, cd - 24)[0]
    start = cd - (size + 8)
    if start < 0 or struct.unpack_from("<Q", data, start)[0] != size:
        raise ValueError("damaged APK Signing Block")
    eocd -= cd - start
    out = bytearray(data[:start] + data[cd:])
    struct.pack_into("<I", out, eocd + 16, start)
    return bytes(out)


def entries(path: str) -> dict:
    with zipfile.ZipFile(path) as z:
        return {i.filename: (i.CRC, i.file_size, i.compress_type, i.date_time) for i in z.infolist()}


def main() -> int:
    if len(sys.argv) != 3:
        print(__doc__.strip(), file=sys.stderr)
        return 2
    a, b = sys.argv[1:]
    try:
        same = unsigned(open(a, "rb").read()) == unsigned(open(b, "rb").read())
    except (OSError, ValueError, struct.error) as e:
        print(f"cannot read: {e}", file=sys.stderr)
        return 2
    if same:
        print("IDENTICAL apart from the signature")
        return 0
    ea, eb = entries(a), entries(b)
    for name in sorted(set(ea) | set(eb)):
        if ea.get(name) != eb.get(name):
            print(f"differs: {name}")
    if list(ea) != list(eb):
        print("differs: entry order")
    print("DIFFERENT")
    return 1


if __name__ == "__main__":
    sys.exit(main())
