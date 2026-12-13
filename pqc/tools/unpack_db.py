#!/usr/bin/env python3
"""Unpack the .xz test-vector database with Python's lzma module (no xz tool
needed, so it works the same on Windows and Linux).

    unpack_db.py <in.sqlite.xz> <out.sqlite>
"""
import lzma
import os
import shutil
import sys


def main():
    if len(sys.argv) != 3:
        print(__doc__.strip(), file=sys.stderr)
        return 2
    src, dst = sys.argv[1], sys.argv[2]
    os.makedirs(os.path.dirname(os.path.abspath(dst)), exist_ok=True)
    tmp = dst + ".part"
    with lzma.open(src, "rb") as fin, open(tmp, "wb") as fout:
        shutil.copyfileobj(fin, fout, 1 << 20)
    os.replace(tmp, dst)
    print("unpacked %s (%d bytes)" % (dst, os.path.getsize(dst)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
