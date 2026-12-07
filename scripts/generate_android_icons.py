#!/usr/bin/env python3
"""
Generate Android mipmap launcher icons (ic_launcher.png & ic_launcher_round.png)
from the master 1024x1024 RAMForge PNG icon using Pillow.
"""

import os
from PIL import Image, ImageDraw

DENSITIES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}


def make_rounded_mask(size: int, radius: int) -> Image.Image:
    mask = Image.new("L", (size, size), 0)
    draw = ImageDraw.Draw(mask)
    draw.rounded_rectangle([(0, 0), (size - 1, size - 1)], radius=radius, fill=255)
    return mask


def make_circle_mask(size: int) -> Image.Image:
    mask = Image.new("L", (size, size), 0)
    draw = ImageDraw.Draw(mask)
    draw.ellipse([(0, 0), (size - 1, size - 1)], fill=255)
    return mask


def main() -> None:
    repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    src_icon = os.path.join(
        repo_root,
        "RAMForge",
        "Assets.xcassets",
        "AppIcon.appiconset",
        "AppIcon-1024.png",
    )
    res_dir = os.path.join(repo_root, "android", "app", "src", "main", "res")

    base = Image.open(src_icon).convert("RGBA")
    for folder, px in DENSITIES.items():
        out_dir = os.path.join(res_dir, folder)
        os.makedirs(out_dir, exist_ok=True)

        resized = base.resize((px, px), Image.Resampling.LANCZOS)

        # Standard rounded-square launcher icon
        sq = Image.new("RGBA", (px, px), (0, 0, 0, 0))
        sq.paste(resized, (0, 0), make_rounded_mask(px, max(4, px // 5)))
        sq.save(os.path.join(out_dir, "ic_launcher.png"), "PNG")

        # Round launcher icon
        rnd = Image.new("RGBA", (px, px), (0, 0, 0, 0))
        rnd.paste(resized, (0, 0), make_circle_mask(px))
        rnd.save(os.path.join(out_dir, "ic_launcher_round.png"), "PNG")

    print(f"Generated {len(DENSITIES) * 2} Android launcher PNG icons under {res_dir}")


if __name__ == "__main__":
    main()
