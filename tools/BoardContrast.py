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


import struct
import zlib


def read_png(path):
    """Decode a PNG with the standard library only.

    The first version of this gate needed Pillow, and on the runner it was not installed: the gate then failed
    with "PIECES BELOW THE BAR", which is a lie about the board when the real problem is a missing library. No
    dependency, no such state.
    """
    with open(path, "rb") as fh:
        data = fh.read()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("not a PNG")
    pos, idat, palette, width, height, depth, colour = 8, b"", None, 0, 0, 8, 6
    while pos < len(data):
        length = struct.unpack(">I", data[pos:pos + 4])[0]
        kind = data[pos + 4:pos + 8]
        body = data[pos + 8:pos + 8 + length]
        pos += 12 + length
        if kind == b"IHDR":
            width, height, depth, colour, _comp, _filt, interlace = struct.unpack(">IIBBBBB", body)
            if depth != 8 or interlace != 0:
                raise ValueError("only 8-bit non-interlaced PNGs")
        elif kind == b"PLTE":
            palette = body
        elif kind == b"IDAT":
            idat += body
        elif kind == b"IEND":
            break
    channels = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}[colour]
    raw = zlib.decompress(idat)
    stride = width * channels
    out = []
    prev = bytearray(stride)
    at = 0
    for _ in range(height):
        ftype = raw[at]
        at += 1
        line = bytearray(raw[at:at + stride])
        at += stride
        if ftype == 1:
            for i in range(channels, stride):
                line[i] = (line[i] + line[i - channels]) & 0xFF
        elif ftype == 2:
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 0xFF
        elif ftype == 3:
            for i in range(stride):
                left = line[i - channels] if i >= channels else 0
                line[i] = (line[i] + ((left + prev[i]) >> 1)) & 0xFF
        elif ftype == 4:
            for i in range(stride):
                a = line[i - channels] if i >= channels else 0
                b = prev[i]
                c = prev[i - channels] if i >= channels else 0
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pr = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
                line[i] = (line[i] + pr) & 0xFF
        row = []
        for x in range(width):
            px = line[x * channels:(x + 1) * channels]
            if colour == 2:
                row.append((px[0], px[1], px[2]))
            elif colour == 6:
                row.append((px[0], px[1], px[2]))
            elif colour == 0:
                row.append((px[0], px[0], px[0]))
            elif colour == 4:
                row.append((px[0], px[0], px[0]))
            else:
                i = px[0] * 3
                row.append((palette[i], palette[i + 1], palette[i + 2]))
        out.append(row)
        prev = line
    return width, height, out


def write_png(path, width, height, rows):
    """RGB8 writer, used only by the self-test to build inputs that are known to be wrong."""
    raw = bytearray()
    for row in rows:
        raw.append(0)
        for px in row:
            raw.extend(px)
    def chunk(kind, body):
        return (struct.pack(">I", len(body)) + kind + body
                + struct.pack(">I", zlib.crc32(kind + body) & 0xFFFFFFFF))
    with open(path, "wb") as fh:
        fh.write(b"\x89PNG\r\n\x1a\n")
        fh.write(chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)))
        fh.write(chunk(b"IDAT", zlib.compress(bytes(raw), 6)))
        fh.write(chunk(b"IEND", b""))


class Image:
    def __init__(self, width, height, rows):
        self.size = (width, height)
        self._rows = rows

    def getpixel(self, xy):
        x, y = xy
        return self._rows[y][x]

    def crop(self, box):
        l, t, r, b = box
        l = max(0, l); t = max(0, t)
        r = min(self.size[0], r); b = min(self.size[1], b)
        return Image(r - l, b - t, [row[l:r] for row in self._rows[t:b]])


def open_image(path):
    w, h, rows = read_png(path)
    return Image(w, h, rows)

MIN_RATIO = 3.0
MIN_STROKE_PX = 2
MIN_FILL_PX = 150  # the piece's own colour must still be visibly there, in real pixels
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


def _synthetic_board(path, board_origin, outlined, page=(0x0A, 0x0D, 0x13),
                     light=(0xE8, 0xED, 0xF4), dark=(0x4C, 0x7A, 0x6B)):
    """Build a screenshot-like image with a board, a white piece on a light square and a black one on a dark."""
    w, h = 1080, 2400
    rows = [[page] * w for _ in range(h)]
    left, top, side = board_origin
    cell = side // 8
    for r in range(8):
        for c in range(8):
            rank = 7 - r
            colour = light if (c + rank) % 2 == 1 else dark
            for y in range(top + r * cell, top + (r + 1) * cell):
                if 0 <= y < h:
                    row = rows[y]
                    for x in range(left + c * cell, left + (c + 1) * cell):
                        if 0 <= x < w:
                            row[x] = colour
    # White piece on a light square (c=2,r=6 is light: file c=2, rank 1 -> odd -> light) and a black piece on a
    # dark square (c=0,r=7 -> rank 0, even -> dark).
    def disc(cx, cy, radius, colour, outline=None):
        for y in range(max(0, cy - radius - 4), min(h, cy + radius + 4)):
            for x in range(max(0, cx - radius - 4), min(w, cx + radius + 4)):
                d = ((x - cx) ** 2 + (y - cy) ** 2) ** 0.5
                if d <= radius:
                    rows[y][x] = colour
                elif outline and d <= radius + 6:
                    rows[y][x] = outline
    cellc = lambda c, r: (left + c * cell + cell // 2, top + r * cell + cell // 2)
    disc(*cellc(2, 6), cell // 3, (0xF7, 0xFA, 0xFF), (0x0A, 0x0D, 0x13) if outlined else None)
    disc(*cellc(0, 7), cell // 3, (0x1B, 0x22, 0x30), (0xF7, 0xFA, 0xFF) if outlined else None)
    write_png(path, w, h, rows)


def selftest():
    """A gate that has never failed on purpose is not a gate. Each case below is built to be wrong."""
    import os
    import subprocess
    tmp = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "build", "gate-selftest")
    os.makedirs(tmp, exist_ok=True)
    fen = "8/8/8/8/8/8/2P5/p7"
    good = os.path.join(tmp, "good.png")
    blank = os.path.join(tmp, "blank.png")
    no_outline = os.path.join(tmp, "no-outline.png")
    _synthetic_board(good, (100, 300, 800), outlined=True)
    _synthetic_board(no_outline, (100, 300, 800), outlined=False)
    _synthetic_board(blank, (100, 300, 800), outlined=True)
    cases = [
        ("board with outlined pieces passes", good, "100,300,900,1100", fen, 0, "ALL PIECES READ"),
        ("white piece without an outline is caught", no_outline, "100,300,900,1100", fen, 1, "PIECES UNREADABLE"),
        ("a rect on the page background says RECT WRONG", blank, "0,0,800,800", fen, 2, "RECT WRONG"),
        ("a shifted rect says RECT WRONG", good, "100,180,900,980", fen, 2, "RECT WRONG"),
        ("an unreadable image says GATE_UNAVAILABLE", "/nonexistent.png", "0,0,8,8", fen, 3, "GATE_UNAVAILABLE"),
    ]
    failures = 0
    for name, shot, rect, placement, want_code, want_text in cases:
        proc = subprocess.run(
            [sys.executable, os.path.abspath(__file__), shot, rect, placement],
            capture_output=True, text=True)
        ok = proc.returncode == want_code and want_text in proc.stdout
        if not ok:
            failures += 1
        print("%s  %s  (exit %d, wanted %d%s)" % (
            "PASS" if ok else "FAIL", name, proc.returncode, want_code,
            "" if want_text in proc.stdout else ", text %r missing" % want_text))
    print("GATE SELFTEST PASSED" if failures == 0 else "GATE SELFTEST FAILED: %d cases" % failures)
    return 0 if failures == 0 else 1


def main():
    if len(sys.argv) > 1 and sys.argv[1] == "--selftest":
        return selftest()
    shot, rect, fen = sys.argv[1], sys.argv[2], sys.argv[3]
    out_path = sys.argv[4] if len(sys.argv) > 4 else None
    theme_path = sys.argv[5] if len(sys.argv) > 5 else "app/src/main/java/com/chessvision/ai/ui/theme/Theme.kt"
    theme = parse_theme(theme_path)
    white_fill = theme.get("WhitePiece", (247, 250, 255))
    black_fill = theme.get("BlackPiece", (27, 34, 48))
    outline_dark = theme.get("PieceOutlineDark", (10, 13, 19))
    outline_light = theme.get("PieceOutlineLight", (247, 250, 255))

    try:
        img = open_image(shot)
    except Exception as error:
        print("GATE_UNAVAILABLE: cannot read %s (%s)" % (shot, error))
        if out_path:
            with open(out_path, "w") as fh:
                fh.write("GATE_UNAVAILABLE: cannot read %s (%s)\n" % (shot, error))
        return 3
    square_tokens = [theme.get("BoardLight"), theme.get("BoardDark"),
                     theme.get("BoardLightWarm"), theme.get("BoardDarkWarm")]
    square_tokens = [t for t in square_tokens if t]

    def rect_score(candidate):
        parts = candidate.split(",")
        if len(parts) != 4:
            return 1e9
        try:
            l, t, r, b = [int(v) for v in parts]
        except ValueError:
            return 1e9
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

    candidates = [c.strip() for c in rect.split(";") if c.strip() and len(c.split(",")) == 4]
    scored = sorted(((rect_score(c), c) for c in candidates))
    if not candidates:
        print("RECT WRONG: no usable rect was supplied")
        return 2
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
    total_pieces = sum(1 for row in grid for p in row if p)
    measured = read = 0
    by_fill_only = by_outline_only = by_both = 0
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
            # What matters is that the piece's own colour is still there in a real amount, not that it dominates:
            # a thin glyph like the bishop is mostly ring at the edges and that is fine as long as it reads.
            fill_share = len(fill_px) / float(w * h)
            measured += 1
            fill_ok = fill_ratio >= MIN_RATIO
            ring_ok = outline is not None and outline_ratio >= MIN_RATIO and outline_vs_fill >= MIN_RATIO \
                and stroke >= MIN_STROKE_PX and len(fill_px) >= MIN_FILL_PX
            ok = fill_ok or ring_ok
            if ok:
                read += 1
                if fill_ok and ring_ok:
                    by_both += 1
                elif fill_ok:
                    by_fill_only += 1
                else:
                    by_outline_only += 1
            else:
                unreadable += 1
            lines.append("%s  %s %s  square=#%02X%02X%02X fill=#%02X%02X%02X fill=%.2f  "
                         "outline=#%02X%02X%02X outline=%.2f outline_vs_fill=%.2f stroke=%dpx cover=%.0f%% fill_px=%d  %s" % (
                             "PASS" if ok else "FAIL", piece, square_name, *square, *fill, fill_ratio,
                             *(outline if outline else (0, 0, 0)), outline_ratio, outline_vs_fill, stroke,
                             cover * 100, len(fill_px),
                             "fill carries it" if fill_ok else ("outline carries it" if ring_ok else "UNREADABLE")))

    head = ["board contrast on %s, rect %s, min %.1f:1, outline at least %d px" % (
        shot.split("/")[-1], rect, MIN_RATIO, MIN_STROKE_PX)]
    lines = head + lines
    # Counted per piece, against the FEN. The first version added a "read by fill" tally and a "read by outline"
    # tally, so a piece that satisfied both was counted twice and 32 pieces read as 48.
    lines.append("%d of %d pieces in the FEN were measured and read (fill alone %d, outline alone %d, both %d); "
                 "unreadable %d" % (read, total_pieces, by_fill_only, by_outline_only, by_both, unreadable))
    if measured != total_pieces:
        lines.append("PIECE COUNT MISMATCH: the FEN has %d pieces, %d were found on screen" % (
            total_pieces, measured))
        unreadable += 1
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
