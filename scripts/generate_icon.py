#!/usr/bin/env python3
"""
Generate a crisp 1024x1024 RGBA PNG App Icon for RAMForge using Python stdlib only.
Design: Deep slate rounded-friendly canvas, glowing cyan RAM module frame with pins,
and an orange/emerald stress telemetry pulse wave.
"""

import math
import os
import struct
import zlib

SIZE = 1024


def clamp(v: float, lo: float = 0.0, hi: float = 255.0) -> int:
    if v < lo:
        return int(lo)
    if v > hi:
        return int(hi)
    return int(v)


def blend(bg: tuple[float, float, float], fg: tuple[float, float, float], alpha: float) -> tuple[float, float, float]:
    if alpha <= 0.0:
        return bg
    if alpha >= 1.0:
        return fg
    inv = 1.0 - alpha
    return (
        bg[0] * inv + fg[0] * alpha,
        bg[1] * inv + fg[1] * alpha,
        bg[2] * inv + fg[2] * alpha,
    )


def sdf_rounded_box(px: float, py: float, cx: float, cy: float, half_w: float, half_h: float, r: float) -> float:
    dx = abs(px - cx) - half_w + r
    dy = abs(py - cy) - half_h + r
    outside = math.hypot(max(dx, 0.0), max(dy, 0.0))
    inside = min(max(dx, dy), 0.0)
    return outside + inside - r


def dist_segment(px: float, py: float, x1: float, y1: float, x2: float, y2: float) -> float:
    vx = x2 - x1
    vy = y2 - y1
    wx = px - x1
    wy = py - y1
    len_sq = vx * vx + vy * vy
    if len_sq == 0.0:
        return math.hypot(wx, wy)
    t = max(0.0, min(1.0, (wx * vx + wy * vy) / len_sq))
    proj_x = x1 + t * vx
    proj_y = y1 + t * vy
    return math.hypot(px - proj_x, py - proj_y)


def generate_png(output_path: str) -> None:
    os.makedirs(os.path.dirname(output_path), exist_ok=True)

    # Pulse waveform points across the central RAM chip
    wave_pts = [
        (250.0, 520.0),
        (345.0, 520.0),
        (395.0, 465.0),
        (445.0, 575.0),
        (505.0, 345.0),
        (565.0, 650.0),
        (620.0, 445.0),
        (675.0, 520.0),
        (774.0, 520.0),
    ]

    # Pins along top, bottom, left, right of RAM die
    pin_centers_x = [340.0, 412.0, 484.0, 556.0, 628.0, 700.0]
    pin_centers_y = [395.0, 465.0, 535.0, 605.0]

    raw_rows = bytearray()
    for y in range(SIZE):
        raw_rows.append(0)  # PNG filter type 0 (None)
        ny = y / (SIZE - 1)
        for x in range(SIZE):
            nx = x / (SIZE - 1)

            # Deep obsidian-navy radial + vertical gradient
            dx_c = nx - 0.5
            dy_c = ny - 0.44
            rad = math.sqrt(dx_c * dx_c + dy_c * dy_c)
            glow = max(0.0, 1.0 - rad * 1.45)

            r = 10.0 + 18.0 * (1.0 - ny) + 28.0 * (glow ** 2)
            g = 15.0 + 26.0 * (1.0 - ny) + 52.0 * (glow ** 2)
            b = 28.0 + 42.0 * (1.0 - ny) + 82.0 * (glow ** 2)
            col = (r, g, b)

            # Subtle technical grid lines
            if (x % 64 == 0 or y % 64 == 0) and rad < 0.65:
                grid_alpha = 0.06 * (1.0 - rad / 0.65)
                col = blend(col, (56.0, 189.0, 248.0), grid_alpha)

            # Outer subtle ring aura
            ring_d = abs(math.hypot(x - 512.0, y - 512.0) - 395.0)
            if ring_d < 22.0:
                a = 0.14 * max(0.0, 1.0 - ring_d / 22.0)
                col = blend(col, (34.0, 211.0, 238.0), a)

            # Metallic pins around the RAM package
            for px_c in pin_centers_x:
                d_top = sdf_rounded_box(x, y, px_c, 272.0, 14.0, 34.0, 6.0)
                d_bot = sdf_rounded_box(x, y, px_c, 752.0, 14.0, 34.0, 6.0)
                d_pin = min(d_top, d_bot)
                if d_pin < 2.0:
                    a = max(0.0, min(1.0, 1.0 - d_pin * 0.5))
                    pin_col = (56.0, 189.0, 248.0) if (px_c < 520.0) else (251.0, 146.0, 60.0)
                    col = blend(col, pin_col, a * 0.9)

            for py_c in pin_centers_y:
                d_left = sdf_rounded_box(x, y, 224.0, py_c, 34.0, 14.0, 6.0)
                d_right = sdf_rounded_box(x, y, 800.0, py_c, 34.0, 14.0, 6.0)
                d_pin = min(d_left, d_right)
                if d_pin < 2.0:
                    a = max(0.0, min(1.0, 1.0 - d_pin * 0.5))
                    pin_col = (56.0, 189.0, 248.0)
                    col = blend(col, pin_col, a * 0.9)

            # Outer RAM module chassis
            d_outer = sdf_rounded_box(x, y, 512.0, 512.0, 256.0, 218.0, 44.0)
            if d_outer < 18.0 and d_outer > 0.0:
                # Outer cyan glow
                a = 0.25 * (1.0 - d_outer / 18.0)
                col = blend(col, (34.0, 211.0, 238.0), a)
            if d_outer < 2.0:
                a = max(0.0, min(1.0, 1.0 - d_outer * 0.5))
                col = blend(col, (20.0, 32.0, 52.0), a)
                # Rim stroke
                if d_outer > -10.0:
                    rim_a = max(0.0, min(1.0, 1.0 - abs(d_outer + 4.0) / 5.0))
                    col = blend(col, (56.0, 189.0, 248.0), rim_a * 0.95)

            # Inner die cavity
            d_inner = sdf_rounded_box(x, y, 512.0, 512.0, 218.0, 180.0, 28.0)
            if d_inner < 2.0:
                a = max(0.0, min(1.0, 1.0 - d_inner * 0.5))
                col = blend(col, (11.0, 18.0, 31.0), a)
                if d_inner > -4.0:
                    col = blend(col, (30.0, 64.0, 100.0), 0.7)

            # Heat / load bars on upper & lower interior edges
            for i in range(6):
                bx = 342.0 + i * 68.0
                d_bar_t = sdf_rounded_box(x, y, bx, 362.0, 22.0, 8.0, 4.0)
                if d_bar_t < 1.5:
                    a = max(0.0, min(1.0, 1.0 - d_bar_t * 0.6))
                    bar_col = (52.0, 211.0, 153.0) if i < 3 else ((251.0, 191.0, 36.0) if i < 5 else (248.0, 113.0, 113.0))
                    col = blend(col, bar_col, a * 0.85)
                d_bar_b = sdf_rounded_box(x, y, bx, 662.0, 22.0, 8.0, 4.0)
                if d_bar_b < 1.5:
                    a = max(0.0, min(1.0, 1.0 - d_bar_b * 0.6))
                    col = blend(col, (34.0, 211.0, 238.0), a * 0.45)

            # Memory pressure waveform with glowing trail
            min_wave_d = 1e9
            for i in range(len(wave_pts) - 1):
                x1, y1 = wave_pts[i]
                x2, y2 = wave_pts[i + 1]
                d = dist_segment(x, y, x1, y1, x2, y2)
                if d < min_wave_d:
                    min_wave_d = d

            # Color gradient along waveform: cyan -> orange -> emerald
            t_x = max(0.0, min(1.0, (x - 250.0) / 524.0))
            if t_x < 0.5:
                k = t_x * 2.0
                wave_col = (
                    34.0 * (1.0 - k) + 251.0 * k,
                    211.0 * (1.0 - k) + 146.0 * k,
                    238.0 * (1.0 - k) + 60.0 * k,
                )
            else:
                k = (t_x - 0.5) * 2.0
                wave_col = (
                    251.0 * (1.0 - k) + 52.0 * k,
                    146.0 * (1.0 - k) + 211.0 * k,
                    60.0 * (1.0 - k) + 153.0 * k,
                )

            if min_wave_d < 34.0:
                glow_a = 0.35 * ((1.0 - min_wave_d / 34.0) ** 2)
                col = blend(col, wave_col, glow_a)
            if min_wave_d < 10.5:
                stroke_a = max(0.0, min(1.0, (10.5 - min_wave_d) / 2.5))
                col = blend(col, wave_col, stroke_a)
            if min_wave_d < 4.0:
                core_a = max(0.0, min(1.0, (4.0 - min_wave_d) / 2.0))
                col = blend(col, (248.0, 250.0, 252.0), core_a * 0.75)

            raw_rows.append(clamp(col[0]))
            raw_rows.append(clamp(col[1]))
            raw_rows.append(clamp(col[2]))
            raw_rows.append(255)

    def make_chunk(chunk_type: bytes, data: bytes) -> bytes:
        crc = zlib.crc32(chunk_type + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + chunk_type + data + struct.pack(">I", crc)

    ihdr = struct.pack(">IIBBBBB", SIZE, SIZE, 8, 6, 0, 0, 0)  # 8-bit RGBA
    idat = zlib.compress(bytes(raw_rows), level=6)

    png_bytes = (
        b"\x89PNG\r\n\x1a\n"
        + make_chunk(b"IHDR", ihdr)
        + make_chunk(b"IDAT", idat)
        + make_chunk(b"IEND", b"")
    )

    with open(output_path, "wb") as f:
        f.write(png_bytes)
    print(f"Generated {output_path} ({len(png_bytes)} bytes)")


if __name__ == "__main__":
    repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    out = os.path.join(
        repo_root,
        "RAMForge",
        "Assets.xcassets",
        "AppIcon.appiconset",
        "AppIcon-1024.png",
    )
    generate_png(out)
