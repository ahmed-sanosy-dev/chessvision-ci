#!/usr/bin/env python3
"""Print the screen point to tap for a label in a uiautomator dump.

Compose renders a Button as a clickable View wrapping a TextView, so the node carrying the text is
clickable="false" and the clickable one has no text at all. Matching the text node by itself tapped the
section header "تحليل" instead of the button (run 50861375092, still showed "متحللتش"). This walks up to the
clickable ancestor and returns its centre.

usage: ui_tap_point.py ui.xml "label"  ->  "x y" (or nothing and exit 1)
"""
import sys
import xml.etree.ElementTree as ET


def centre(node):
    b = node.get("bounds", "")
    try:
        left_top, right_bottom = b.split("][")
        x1, y1 = [int(v) for v in left_top.strip("[").split(",")]
        x2, y2 = [int(v) for v in right_bottom.strip("]").split(",")]
        return (x1 + x2) // 2, (y1 + y2) // 2
    except Exception:
        return None


def main():
    path, label = sys.argv[1], sys.argv[2]
    root = ET.parse(path).getroot()
    parents = {child: parent for parent in root.iter() for child in parent}
    matches = [n for n in root.iter("node") if n.get("text") == label]
    if not matches:
        return 1
    for node in matches:
        walk = node
        while walk is not None:
            if walk.get("clickable") == "true":
                point = centre(walk)
                if point:
                    print(point[0], point[1])
                    return 0
            walk = parents.get(walk)
    # Nothing clickable carries it: fall back to the last match, which is the button rather than the header.
    point = centre(matches[-1])
    if point:
        print(point[0], point[1])
        return 0
    return 1


if __name__ == "__main__":
    sys.exit(main())
