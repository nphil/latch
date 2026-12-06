#!/usr/bin/env python3
"""One contact-sheet PNG per form factor from the Roborazzi snapshots.

Usage: tools/contact-sheet.py [snapshot_dir] [out_dir]
Snapshot names start with the form factor (phone-, tablet-landscape-,
tablet-portrait-, banner-); everything else is grouped under "other".
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw

SRC = Path(sys.argv[1] if len(sys.argv) > 1 else "ui/src/test/snapshots")
OUT = Path(sys.argv[2] if len(sys.argv) > 2 else "build/contact-sheets")
FACTORS = ["tablet-landscape", "tablet-portrait", "phone", "banner"]
THUMB_H = 600
COLS = 6
LABEL_H = 28


def factor(name: str) -> str:
    return next((f for f in FACTORS if name.startswith(f + "-")), "other")


def main() -> None:
    groups: dict[str, list[Path]] = {}
    for png in sorted(SRC.rglob("*.png")):
        groups.setdefault(factor(png.name), []).append(png)
    OUT.mkdir(parents=True, exist_ok=True)
    for key, files in groups.items():
        thumbs = []
        for f in files:
            with Image.open(f) as im:
                w = round(im.width * THUMB_H / im.height)
                thumbs.append((f"{f.parent.name}/{f.stem}", im.convert("RGB").resize((w, THUMB_H))))
        cell_w = max(t.width for _, t in thumbs)
        cols = min(COLS, len(thumbs))
        rows = -(-len(thumbs) // cols)
        sheet = Image.new("RGB", (cols * cell_w, rows * (THUMB_H + LABEL_H)), "white")
        draw = ImageDraw.Draw(sheet)
        for i, (label, t) in enumerate(thumbs):
            x, y = (i % cols) * cell_w, (i // cols) * (THUMB_H + LABEL_H)
            sheet.paste(t, (x, y + LABEL_H))
            draw.text((x + 6, y + 8), label, fill="black")
        target = OUT / f"{key}.png"
        sheet.save(target)
        print(target, sheet.size)


if __name__ == "__main__":
    main()
