#!/usr/bin/env python3
"""Measure the board as it is drawn, piece by piece, including the outline.

Two gates failed before this one. A list of colour pairs said PASS while eight white pieces were invisible on
the light squares (WhitePiece #F7FAFF on BoardLight #E8EDF4 = 1.12:1). Then the first pixel version measured
"the pixel furthest from the square", which after the outline existed became the outline, not the piece - the
same hole moved one step along. So each cell is now split into its own colours: the square (from the cell's
border ring), the piece fill, and the outline, each compared separately and reported as its own number.

A piece is readable when the fill itself reaches 3:1 against its square, or when the outline does and is at
least 2 px wide on the device. A white piece on a light square cannot reach 3:1 without turning the light
square into a mid grey, so the outline is what carries it there; that is reported, not hidden.

usage: BoardContrast.py shot.png "l,t,r,b" "<FEN>" [out.txt] [Theme.kt]
exit 1 when any piece is unreadable.
"""
import sys
from collections import Counter

from PIL import Image

MIN_RATIO = 3.0
MIN_STROKE_PX = 2
MIN_FILL_COVER = 0.30
TOLERANCE = 70.0


def channel(c):
    s = c / 255.0
    return s / 12.92 if s <= 0.03928 else ((s + 0.055) / 1.055) ** 2.4


def luminance(rgb):
    return 0.2126 * channel(rgb[0]) + 0.7152 * channel(rgb[1]) + 0.0722 * channel(rgb[2])


def ratio(a, b):
    la, lb = luminance(a), luminance(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def dist(a, b):
    return abs(a[0] - b[0]) + abs(a[1] - b[1]) + abs(a[2] - b[2])


def parse_theme(path):
    import re
    out = {}
    try:
        src = open(path, encoding="utf-8").read()
    except OSError:
        return out
    for m in re.finditer(r"val (\w+) = Color\(0x([0-9A-Fa-f]{8})\)", src):
        v = int(m.group(2), 16)
        out[m.group(1)] = ((v >> 16) & 0xFF, (v >> 8) & 0xFF, v & 0xFF)
    return out


def pieces_from_fen(fen):
    grid = [[None] * 8 for _ in range(8)]
    for r, row in enumerate(fen.split(" ")[0].split("/")):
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
    theme_path = sys.argv[5] if len(sys.argv) > 5 else "app/src/main/java/com/chessvision/ai/ui/theme/Theme.kt"
    theme = parse_theme(theme_path)
    white_fill = theme.get("WhitePiece", (247, 250, 255))
    black_fill = theme.get("BlackPiece", (27, 34, 48))
    outline_dark = theme.get("PieceOutlineDark", (10, 13, 19))
    outline_light = theme.get("PieceOutlineLight", (247, 250, 255))

    img = Image.open(shot).convert("RGB")
    square_tokens = [theme.get("BoardLight"), theme.get("BoardDark"),
                     theme.get("BoardLightWarm"), theme.get("BoardDarkWarm")]
    square_tokens = [t for t in square_tokens if t]

    def rect_score(candidate):
        l, t, r, b = [int(v) for v in candidate.split(",")]
        if r <= l or b <= t:
            return 1e9
        best = 1e9
        for (row, col) in ((0, 0), (0, 1), (1, 0), (7, 7)):
            cw, ch = (r - l) / 8.0, (b - t) / 8.0
            x0, y0 = int(l + col * cw), int(t + row * ch)
            cell = img.crop((x0, y0, x0 + max(2, int(cw)), y0 + max(2, int(ch))))
            w, h = cell.size
            ring = Counter()
            for y in range(h):
                for x in range(w):
                    if x < w * 0.12 or x > w * 0.88 or y < h * 0.12 or y > h * 0.88:
                        ring[cell.getpixel((x, y))] += 1
            if not ring:
                return 1e9
            colour = ring.most_common(1)[0][0]
            best = min(best, min(dist(colour, t) for t in square_tokens))
        return best

    candidates = [c for c in rect.split(";") if c.strip()]
    scored = sorted(((rect_score(c), c) for c in candidates))
    chosen = scored[0][1]
    left, top, right, bottom = [int(v) for v in chosen.split(",")]
    rect = chosen
    grid = pieces_from_fen(fen)
    cw = (right - left) / 8.0
    ch = (bottom - top) / 8.0

    # Before measuring anything, prove the rect is really the board: 64 cell backgrounds must be exactly the
    # two theme square colours, laid out as a chessboard. A rect that is 127 px off samples the page background
    # and would otherwise be reported as "the pieces are invisible", which sends the fix to the wrong place.
    def ring_colour(row, col):
        x0, y0 = int(left + col * cw), int(top + row * ch)
        x1, y1 = int(left + (col + 1) * cw), int(top + (row + 1) * ch)
        cell = img.crop((x0, y0, x1, y1))
        w, h = cell.size
        ring = Counter()
        for y in range(h):
            for x in range(w):
                if x < w * 0.12 or x > w * 0.88 or y < h * 0.12 or y > h * 0.88:
                    ring[cell.getpixel((x, y))] += 1
        return ring.most_common(1)[0][0] if ring else None

    board_light = theme.get("BoardLight")
    board_dark = theme.get("BoardDark")
    grid_colours = [[ring_colour(r, c) for c in range(8)] for r in range(8)]
    bad = [(r, c, col) for r in range(8) for c, col in enumerate(grid_colours[r])
           if col is None or min(dist(col, board_light), dist(col, board_dark)) > 24]
    def pattern_ok(flipped):
        wrong = 0
        for r in range(8):
            for c in range(8):
                col = grid_colours[r][c]
                if col is None:
                    wrong += 1
                    continue
                near_light = dist(col, board_light) < dist(col, board_dark)
                rank = r if flipped else 7 - r
                expect_light = (c + rank) % 2 == 1
                if near_light != expect_light:
                    wrong += 1
        return wrong

    wrong_normal, wrong_flipped = pattern_ok(False), pattern_ok(True)
    if bad or min(wrong_normal, wrong_flipped) > 0:
        sample = ", ".join("#%02X%02X%02X" % grid_colours[r][c] for r, c, _ in bad[:3]) if bad else ""
        msg = ("RECT WRONG: the 64 cell backgrounds are not the two board colours in chessboard order "
               "(cells off both tokens: %d%s; pattern mismatches normal=%d flipped=%d). "
               "The rect does not point at the board, so nothing was measured."
               % (len(bad), (": " + sample) if sample else "", wrong_normal, wrong_flipped))
        print(msg)
        if out_path:
            with open(out_path, "w") as fh:
                fh.write(msg + "\n")
        return 2

    lines, unreadable = [], 0
    fill_alone_ok = outline_ok = 0
    seen_white_on_light = seen_black_on_dark = False

    for row in range(8):
        for col in range(8):
            piece = grid[row][col]
            if not piece:
                continue
            x0, y0 = int(left + col * cw), int(top + row * ch)
            x1, y1 = int(left + (col + 1) * cw), int(top + (row + 1) * ch)
            cell = img.crop((x0, y0, x1, y1))
            w, h = cell.size
            ring = Counter()
            for y in range(h):
                for x in range(w):
                    if x < w * 0.12 or x > w * 0.88 or y < h * 0.12 or y > h * 0.88:
                        ring[cell.getpixel((x, y))] += 1
            if not ring:
                continue
            square = ring.most_common(1)[0][0]
            is_white = piece.isupper()
            fill_token = white_fill if is_white else black_fill
            outline_token = outline_dark if is_white else outline_light
            if is_white and luminance(square) > 0.6:
                seen_white_on_light = True
            if (not is_white) and luminance(square) < 0.3:
                seen_black_on_dark = True

            fill_px, outline_px = [], []
            for y in range(int(h * 0.15), int(h * 0.85)):
                for x in range(int(w * 0.15), int(w * 0.85)):
                    p = cell.getpixel((x, y))
                    df, do, ds = dist(p, fill_token), dist(p, outline_token), dist(p, square)
                    if df < TOLERANCE and df <= do and df <= ds:
                        fill_px.append(p)
                    elif do < TOLERANCE and do < ds:
                        outline_px.append(p)

            square_name = "abcdefgh"[col] + str(8 - row)
            if not fill_px:
                unreadable += 1
                lines.append("FAIL  %s %s  piece fill not found (square=#%02X%02X%02X)" % (
                    piece, square_name, *square))
                continue

            fill = tuple(sum(c[i] for c in fill_px) // len(fill_px) for i in range(3))
            fill_ratio = ratio(fill, square)
            outline = None
            outline_ratio = outline_vs_fill = 0.0
            stroke = 0
            if outline_px:
                outline = tuple(sum(c[i] for c in outline_px) // len(outline_px) for i in range(3))
                outline_ratio = ratio(outline, square)
                outline_vs_fill = ratio(outline, fill)
                # Stroke width: the median run of outline pixels along the middle rows of the glyph.
                runs = []
                for y in range(int(h * 0.3), int(h * 0.7), max(1, h // 12)):
                    run = 0
                    for x in range(w):
                        p = cell.getpixel((x, y))
                        if dist(p, outline_token) < TOLERANCE and dist(p, outline_token) <= dist(p, fill_token):
                            run += 1
                        elif run:
                            runs.append(run)
                            run = 0
                    if run:
                        runs.append(run)
                runs.sort()
                stroke = runs[len(runs) // 2] if runs else 0

            # How much of the drawn glyph is still the piece itself: a ring that swallows the fill turns a
            # white piece into a dark outline and the board reads as the wrong colour.
            cover = len(fill_px) / float(len(fill_px) + len(outline_px)) if outline_px else 1.0
            fill_ok = fill_ratio >= MIN_RATIO
            ring_ok = outline is not None and outline_ratio >= MIN_RATIO and outline_vs_fill >= MIN_RATIO \
                and stroke >= MIN_STROKE_PX and cover >= MIN_FILL_COVER
            if fill_ok:
                fill_alone_ok += 1
            if ring_ok:
                outline_ok += 1
            ok = fill_ok or ring_ok
            if not ok:
                unreadable += 1
            lines.append("%s  %s %s  square=#%02X%02X%02X fill=#%02X%02X%02X fill=%.2f  "
                         "outline=#%02X%02X%02X outline=%.2f outline_vs_fill=%.2f stroke=%dpx cover=%.0f%%  %s" % (
                             "PASS" if ok else "FAIL", piece, square_name, *square, *fill, fill_ratio,
                             *(outline if outline else (0, 0, 0)), outline_ratio, outline_vs_fill, stroke,
                             cover * 100,
                             "fill carries it" if fill_ok else ("outline carries it" if ring_ok else "UNREADABLE")))

    head = ["board contrast on %s, rect %s, min %.1f:1, outline at least %d px" % (
        shot.split("/")[-1], rect, MIN_RATIO, MIN_STROKE_PX)]
    lines = head + lines
    lines.append("pieces read by their own fill: %d, by the outline: %d, unreadable: %d" % (
        fill_alone_ok, outline_ok, unreadable))
    if not (seen_white_on_light and seen_black_on_dark):
        lines.append("COVERAGE GAP: needs a white piece on a light square and a black piece on a dark square "
                     "(white_on_light=%s black_on_dark=%s)" % (seen_white_on_light, seen_black_on_dark))
        unreadable += 1
    lines.append("ALL PIECES READ" if unreadable == 0 else "%d PIECES UNREADABLE" % unreadable)
    text = "\n".join(lines)
    print(text)
    if out_path:
        with open(out_path, "w") as fh:
            fh.write(text + "\n")
    return 1 if unreadable else 0


if __name__ == "__main__":
    sys.exit(main())
