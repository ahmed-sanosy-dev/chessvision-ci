#!/usr/bin/env python3
"""Generate synthetic piece templates from open-source piece artwork.

Every cell the app samples becomes a 28x28 luma patch covering 92% of the square. This script
renders each piece of each bundled open-source set onto both square colours at that exact framing,
then stores the mean-subtracted unit-norm vectors the matcher compares against. The result is a
template bank that works on a board nobody has taught the app yet.

Output: app/src/main/assets/synthetic_templates.bin
Layout: magic "CVT1" | uint16 dim | uint16 count | count * (uint8 type, uint8 color, uint8 parity,
        dim*dim int8)
"""
import os
import struct
import subprocess
import sys

from PIL import Image

SETS = ["cburnett", "merida", "alpha", "chessnut", "maestro", "staunty"]
TYPES = ["K", "Q", "R", "B", "N", "P"]          # index 0..5 = king..pawn
COLORS = ["w", "b"]                              # index 0 = white, 1 = black
BACKGROUNDS = [(240, 217, 181), (181, 136, 99)]  # light square, dark square
DIM = 28
CELL = 56
INSET = 0.04


def ensure_pieces(cache="/tmp/sets"):
    for s in SETS:
        d = os.path.join(cache, s)
        os.makedirs(d, exist_ok=True)
        for p in TYPES:
            for c in COLORS:
                out = os.path.join(d, f"{c}{p}.png")
                if os.path.exists(out):
                    continue
                url = f"https://raw.githubusercontent.com/lichess-org/lila/master/public/piece/{s}/{c}{p}.svg"
                svg = os.path.join(d, "tmp.svg")
                if subprocess.run(["curl", "-sSf", "-o", svg, url], capture_output=True).returncode != 0:
                    print("missing", s, c + p, file=sys.stderr)
                    continue
                subprocess.run(["magick", "-background", "none", svg, "-resize", f"{CELL}x{CELL}",
                                "-depth", "8", f"PNG32:{out}"], check=True)


SCALES = [1.0, 0.94, 0.86]   # piece size relative to the cell, as apps draw it


def cell_patch(art, background, scale=1.0):
    cell = Image.new("RGB", (CELL, CELL), background)
    side = max(4, int(round(CELL * scale)))
    piece = art.resize((side, side), Image.LANCZOS)
    offset = (CELL - side) // 2
    cell.paste(piece, (offset, offset), piece)
    margin = int(round(CELL * INSET))
    inner = cell.crop((margin, margin, CELL - margin, CELL - margin))
    return inner.resize((DIM, DIM), Image.LANCZOS)


def to_vector(img):
    px = img.convert("L").load()
    vals = [float(px[x, y]) for y in range(DIM) for x in range(DIM)]
    mean = sum(vals) / len(vals)
    vals = [v - mean for v in vals]
    norm = sum(v * v for v in vals) ** 0.5
    if norm < 1e-6:
        return None
    return [v / norm for v in vals]


def main():
    out_path = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/synthetic_templates.bin"
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    ensure_pieces()
    entries = []
    for set_name in SETS:
        for ti, t in enumerate(TYPES):
            for ci, c in enumerate(COLORS):
                path = f"/tmp/sets/{set_name}/{c}{t}.png"
                if not os.path.exists(path):
                    continue
                art = Image.open(path).convert("RGBA")
                for pi, bg in enumerate(BACKGROUNDS):
                    for scale in SCALES:
                        vec = to_vector(cell_patch(art, bg, scale))
                        if vec is None:
                            continue
                        entries.append((ti, ci, pi, vec))
    with open(out_path, "wb") as fh:
        fh.write(b"CVT1")
        fh.write(struct.pack("<HH", DIM, len(entries)))
        for ti, ci, pi, vec in entries:
            fh.write(struct.pack("<BBB", ti, ci, pi))
            fh.write(struct.pack(f"<{DIM * DIM}b",
                                 *[max(-127, min(127, int(round(v * 127)))) for v in vec]))
    print(f"{len(entries)} templates -> {out_path} ({os.path.getsize(out_path)} bytes)")


if __name__ == "__main__":
    main()
