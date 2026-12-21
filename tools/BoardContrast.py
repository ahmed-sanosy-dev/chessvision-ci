#!/usr/bin/env python3
"""Measure the pieces as they are actually drawn, not as the palette says they should be.

The colour gate in ContrastTest only knows the token pairs someone remembered to list, and it said PASS while
eight white pieces were invisible on the light squares (WhitePiece #F7FAFF on BoardLight #E8EDF4 = 1.12:1).
This reads the board out of a screenshot: for every square that holds a piece it takes the square's own colour
from the cell's border ring, takes the glyph colour from the pixels furthest from it, and requires a WCAG
contrast of at least 3:1 between them.

usage: BoardContrast.py screenshot.png "left,top,right,bottom" "<FEN placement>" [out.txt]
Exit code 1 when any piece is below the bar.
"""
import sys
from collections import Counter

from PIL import Image

MIN_RATIO = 3.0


def channel(c):
    s = c / 255.0
    return s / 12.92 if s <= 0.03928 else ((s + 0.055) / 1.055) ** 2.4


def luminance(rgb):
    r, g, b = rgb
    return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)


def ratio(a, b):
    la, lb = luminance(a), luminance(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def pieces_from_fen(fen):
    grid = [[None] * 8 for _ in range(8)]
    rows = fen.split(" ")[0].split("/")
    for r, row in enumerate(rows):
        c = 0
        for ch in row:
            if ch.isdigit():
                c += int(ch)
            else:
                if c < 8:
                    grid[r][c] = ch
                c += 1
    return grid


def main():
    shot, rect, fen = sys.argv[1], sys.argv[2], sys.argv[3]
    out_path = sys.argv[4] if len(sys.argv) > 4 else None
    left, top, right, bottom = [int(v) for v in rect.split(",")]
    img = Image.open(shot).convert("RGB")
    grid = pieces_from_fen(fen)
    w = (right - left) / 8.0
    h = (bottom - top) / 8.0
    lines, failed = [], 0
    for row in range(8):
        for col in range(8):
            piece = grid[row][col]
            x0, y0 = int(left + col * w), int(top + row * h)
            x1, y1 = int(left + (col + 1) * w), int(top + (row + 1) * h)
            cell = img.crop((x0, y0, x1, y1))
            cw, ch = cell.size
            ring = Counter()
            inner = Counter()
            for y in range(ch):
                for x in range(cw):
                    p = cell.getpixel((x, y))
                    edge = x < cw * 0.12 or x > cw * 0.88 or y < ch * 0.12 or y > ch * 0.88
                    (ring if edge else inner).putpixel if False else None
                    if edge:
                        ring[p] += 1
                    else:
                        inner[p] += 1
            if not ring:
                continue
            background = ring.most_common(1)[0][0]
            if not inner:
                continue
            # The glyph is whatever inside the cell sits furthest from the square's own colour.
            glyph = max(inner, key=lambda p: abs(luminance(p) - luminance(background)))
            r = ratio(background, glyph)
            square = "abcdefgh"[col] + str(8 - row)
            if piece:
                ok = r >= MIN_RATIO
                if not ok:
                    failed += 1
                lines.append("%s  %s %s  square=%s glyph=%s ratio %.2f" % (
                    "PASS" if ok else "FAIL", piece, square,
                    "#%02X%02X%02X" % background, "#%02X%02X%02X" % glyph, r))
    header = "board contrast on %s, rect %s, min %.1f:1, %d piece squares measured" % (
        shot.split("/")[-1], rect, MIN_RATIO, sum(1 for row in grid for p in row if p))
    lines.insert(0, header)
    lines.append("ALL PIECES READ" if failed == 0 else "%d PIECES BELOW THE BAR" % failed)
    text = "\n".join(lines)
    print(text)
    if out_path:
        with open(out_path, "w") as fh:
            fh.write(text + "\n")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
