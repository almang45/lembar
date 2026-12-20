# /// script
# requires-python = ">=3.11"
# dependencies = ["pillow>=11"]
# ///
"""Generate synthetic webtoon test images for spike C (issue #8).

Writes one tall strip (800x30000) and a set of 800x2000 pages. Every 1000 px
carries a large "y=N" marker, and a 50 px grid shows tile seams when zoomed.
The images are generated, so they are free of third-party rights.

Usage: uv run scripts/gen-webtoon-fixtures.py OUT_DIR [--pages 20]
Push:  adb push OUT_DIR /data/local/tmp/webtoon && adb shell run-as org.coepoe.app.lembar.debug cp -r /data/local/tmp/webtoon files/
"""

from __future__ import annotations

import argparse
import colorsys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

WIDTH = 800
TALL_HEIGHT = 30_000
PAGE_HEIGHT = 2_000
MARK_EVERY = 1_000
GRID = 50
JPEG_QUALITY = 90


def draw_strip(height: int, label: str) -> Image.Image:
    img = Image.new("RGB", (WIDTH, height))
    draw = ImageDraw.Draw(img)
    # Hue cycles every 1000 px so a wrong tile offset is visible at a glance.
    for y in range(height):
        r, g, b = colorsys.hsv_to_rgb((y % MARK_EVERY) / MARK_EVERY, 0.35, 0.95)
        draw.line([(0, y), (WIDTH, y)], fill=(int(r * 255), int(g * 255), int(b * 255)))
    for x in range(0, WIDTH, GRID):
        draw.line([(x, 0), (x, height)], fill=(90, 90, 90))
    for y in range(0, height, GRID):
        draw.line([(0, y), (WIDTH, y)], fill=(90, 90, 90))
    big = ImageFont.load_default(size=120)
    small = ImageFont.load_default(size=28)
    for y in range(0, height, MARK_EVERY):
        draw.rectangle([(0, y), (WIDTH, y + 6)], fill=(200, 0, 0))
        draw.text((40, y + 40), f"y={y}", font=big, fill=(0, 0, 0))
        draw.text((40, y + 190), label, font=small, fill=(0, 0, 0))
    return img


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out_dir", type=Path)
    parser.add_argument("--pages", type=int, default=20)
    args = parser.parse_args()
    if args.pages < 1:
        parser.error("--pages must be >= 1")
    args.out_dir.mkdir(parents=True, exist_ok=True)

    tall = args.out_dir / "tall-800x30000.jpg"
    draw_strip(TALL_HEIGHT, "tall strip 800x30000").save(tall, quality=JPEG_QUALITY)
    for i in range(1, args.pages + 1):
        page = args.out_dir / f"page-{i:03d}.jpg"
        draw_strip(PAGE_HEIGHT, f"page {i:03d} / {args.pages}").save(page, quality=JPEG_QUALITY)

    # Self-check: dimensions are what the spike measures against.
    with Image.open(tall) as check:
        assert check.size == (WIDTH, TALL_HEIGHT), check.size
    print(f"wrote {tall} and {args.pages} pages to {args.out_dir}")


if __name__ == "__main__":
    main()
