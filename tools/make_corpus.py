#!/usr/bin/env python3
"""Build a labelled corpus of chess-board images with real open-source piece artwork.

Pieces come from the Lichess piece sets (SVG, rasterised here with ImageMagick), so the pixels are
the same artwork real sites draw. Each image is a phone-sized screen with one board on it, and the
expected FEN is written next to it in manifest.json.

Usage: python3 make_corpus.py <out-dir>
"""
import json
import os
import subprocess
import sys

from PIL import Image, ImageDraw

SETS = ["cburnett", "merida", "alpha", "chessnut", "maestro", "fresca", "staunty", "gioco", "libra", "tatiana"]
PREFIX = {s: s[:2] for s in SETS}

THEMES = {
    "brown": ((240, 217, 181), (181, 136, 99)),
    "green": ((238, 238, 210), (118, 150, 86)),
    "blue": ((222, 227, 230), (140, 162, 173)),
    "ccgreen": ((235, 236, 208), (119, 149, 86)),
    "grey": ((200, 200, 200), (120, 120, 120)),
}

POSITIONS = {
    "start": "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
    "mid1": "r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4",
    "mid2": "r2q1rk1/pp1bbppp/2n1pn2/2pp4/3P1B2/2PBPN2/PP1N1PPP/R2Q1RK1 w - - 0 9",
    "mid3": "3r2k1/5ppp/8/8/3Q4/8/5PPP/6K1 w - - 0 1",
    "end": "8/5pk1/6p1/8/3K4/5P2/6P1/8 w - - 0 1",
    "promo": "4k3/PPPPPPPP/8/8/8/8/pppppppp/4K3 w - - 0 1",
}
SIZES = [34, 44, 58, 76, 130]


def ensure_pieces(cache="/tmp/sets"):
    for s in SETS:
        d = os.path.join(cache, s)
        os.makedirs(d, exist_ok=True)
        for p in "KQRBNP":
            for c in "wb":
                out = os.path.join(d, f"{c}{p}.png")
                if os.path.exists(out):
                    continue
                url = f"https://raw.githubusercontent.com/lichess-org/lila/master/public/piece/{s}/{c}{p}.svg"
                svg = os.path.join(d, "tmp.svg")
                r = subprocess.run(["curl", "-sSf", "-o", svg, url], capture_output=True)
                if r.returncode != 0:
                    print("missing", s, c + p, file=sys.stderr)
                    continue
                subprocess.run(["magick", "-background", "none", svg, "-resize", "160x160",
                                "-depth", "8", f"PNG32:{out}"], check=True)


def load_pieces(cache="/tmp/sets"):
    bank = {}
    for s in SETS:
        for p in "KQRBNP":
            for c in "wb":
                path = os.path.join(cache, s, f"{c}{p}.png")
                if os.path.exists(path):
                    bank[(s, c, p)] = Image.open(path).convert("RGBA")
    return bank


def board_from_fen(fen):
    rows = fen.split()[0].split("/")
    grid = []
    for row in rows:
        line = []
        for ch in row:
            if ch.isdigit():
                line.extend(["."] * int(ch))
            else:
                line.append(ch)
        grid.append(line)
    return grid


def render(grid, bank, piece_set, theme, cell, canvas_w=1080, canvas_h=2400, top=None):
    light, dark = THEMES[theme]
    side = cell * 8
    img = Image.new("RGB", (canvas_w, canvas_h), (255, 255, 255))
    d = ImageDraw.Draw(img)
    left = (canvas_w - side) // 2
    top = top if top is not None else (canvas_h - side) // 2
    for r in range(8):
        for f in range(8):
            colour = light if (r + f) % 2 == 0 else dark
            x0, y0 = left + f * cell, top + r * cell
            d.rectangle([x0, y0, x0 + cell - 1, y0 + cell - 1], fill=colour)
    for r in range(8):
        for f in range(8):
            piece = grid[r][f]
            if piece == ".":
                continue
            c = "w" if piece.isupper() else "b"
            art = bank.get((piece_set, c, piece.upper()))
            if art is None:
                continue
            scaled = art.resize((cell, cell), Image.LANCZOS)
            img.paste(scaled, (left + f * cell, top + r * cell), scaled)
    return img


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "corpus"
    os.makedirs(out, exist_ok=True)
    ensure_pieces()
    bank = load_pieces()
    manifest = []
    n = 0
    for set_name in SETS:
        for theme in THEMES:
            for pos_name, fen in POSITIONS.items():
                cell = SIZES[n % len(SIZES)]
                top = [None, 300, 700, 1500][n % 4]
                img = render(board_from_fen(fen), bank, set_name, theme, cell, top=top)
                name = f"{set_name}_{theme}_{pos_name}_{cell}.png"
                img.save(os.path.join(out, name))
                manifest.append({"file": name, "fen": fen, "set": set_name, "theme": theme, "cell": cell})
                n += 1
    with open(os.path.join(out, "manifest.json"), "w") as fh:
        json.dump(manifest, fh, indent=1)
    print(f"{n} images -> {out}")


if __name__ == "__main__":
    main()
