#!/usr/bin/env python3
"""Compare a read FEN with the ground-truth FEN, square by square.

Usage: compare_fen.py <truth.fen> <read.fen> [label]
Prints squares correct out of 64, and each square that differs.
"""
import sys

def board_of(fen):
    rows = fen.split()[0].split('/')
    grid = {}
    for r, row in enumerate(rows):
        f = 0
        for ch in row:
            if ch.isdigit():
                f += int(ch)
            else:
                grid[(r, f)] = ch
                f += 1
    return grid

def name(rc):
    r, f = rc
    return "abcdefgh"[f] + str(8 - r)

truth, read = board_of(sys.argv[1]), board_of(sys.argv[2])
label = sys.argv[3] if len(sys.argv) > 3 else ""
same = 0
diffs = []
for rc in [(r, f) for r in range(8) for f in range(8)]:
    t = truth.get(rc, ".")
    v = read.get(rc, ".")
    if t == v:
        same += 1
    else:
        diffs.append(f"{name(rc)}: truth {t} read {v}")
print(f"{label} {same}/64 correct, {64 - same} wrong")
for d in diffs:
    print("  " + d)
