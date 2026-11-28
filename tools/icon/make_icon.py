#!/usr/bin/env python3
"""Generates Ra2Announcer's mod icon (icon.png) in the original Red Alert 2
Soviet style: a metallic gold Hammer & Sickle emblem on a deep crimson field,
framed by a dark steel bezel.

Deterministic (fixed noise seed, no network). Run from the repo root:

    python tools/icon/make_icon.py

Output: icon.png (packed into the mod jar root by build.gradle; Mindustry reads
`mod.root.child("icon.png")` as the mod icon).
"""

import math
import os

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter

FINAL = 512
SS = 2  # supersample factor
S = FINAL * SS

GOLD = (242, 195, 60)
GOLD_HI = (255, 232, 142)
GOLD_LO = (168, 120, 20)
GOLD_DARK = (92, 58, 8)


def hexc(value):
    value = value.lstrip("#")
    return tuple(int(value[i:i + 2], 16) for i in (0, 2, 4))


def radial_red_field(size):
    """Vertical red flag gradient with a warm radial highlight behind the emblem."""
    y = np.linspace(0.0, 1.0, size)[:, None]
    top = np.array(hexc("#A4100C"), dtype=np.float64)
    bottom = np.array(hexc("#4A0504"), dtype=np.float64)
    field = top[None, :] * (1.0 - y[..., None]) + bottom[None, :] * y[..., None]

    xs = np.linspace(-1.0, 1.0, size)[None, :]
    ys = np.linspace(-1.0, 1.0, size)[:, None]
    r = np.sqrt(xs ** 2 + (ys * 0.92) ** 2)
    glow = np.clip(1.0 - r / 0.80, 0.0, 1.0) ** 2
    field = field * (1.0 - 0.36 * glow[..., None]) + np.array(hexc("#CC221B")) * (0.36 * glow[..., None])

    field = np.broadcast_to(field, (size, size, 3)).copy()

    # Faint horizontal fabric/scanline texture matching the RA2 UI aesthetic.
    field += np.sin(np.linspace(0, size * 0.55, size))[:, None, None] * np.array([3.0, 1.65, 1.5])
    return Image.fromarray(np.clip(field, 0, 255).astype(np.uint8), "RGB")


def draw_bezel(img, size):
    """Dark steel frame with a bevelled highlight and a gold hairline, RA2-ish."""
    band = int(size * 0.030)
    frame = Image.new("RGB", (size, size), hexc("#12161d"))
    draw = ImageDraw.Draw(frame)
    draw.rectangle([0, 0, size - 1, size - 1], outline=hexc("#454e5e"), width=max(1, band // 5))
    draw.rectangle([band // 3, band // 3, size - 1 - band // 3, size - 1 - band // 3],
                   outline=hexc("#0b0e13"), width=max(1, band // 6))

    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rectangle([0, 0, size - 1, size - 1], fill=255)
    ImageDraw.Draw(mask).rectangle([band, band, size - 1 - band, size - 1 - band], fill=0)
    img.paste(frame, (0, 0), mask)

    hairline = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    inset = band + max(1, band // 4)
    ImageDraw.Draw(hairline).rectangle([inset, inset, size - 1 - inset, size - 1 - inset],
                                       outline=GOLD_LO + (180,), width=max(1, band // 3))
    img.alpha_composite(hairline)


def rot_pt(px, py, cx, cy, angle_rad):
    """Rotate point (px, py) around (cx, cy) by angle_rad."""
    ca = math.cos(angle_rad)
    sa = math.sin(angle_rad)
    dx, dy = px - cx, py - cy
    return (cx + dx * ca - dy * sa, cy + dx * sa + dy * ca)


def build_sickle_mask(size):
    """Creates a crisp supersampled alpha mask for the Soviet sickle."""
    cx = cy = size / 2.0
    yy, xx = np.mgrid[0:size, 0:size].astype(np.float64)

    # Crescent blade via two offset circles (classic sweeping Soviet sickle curve)
    ox, oy, orad = cx + size * 0.008, cy - size * 0.015, size * 0.285
    ix, iy, irad = cx - size * 0.048, cy - size * 0.042, size * 0.232

    dist_out = np.sqrt((xx - ox) ** 2 + (yy - oy) ** 2)
    dist_in = np.sqrt((xx - ix) ** 2 + (yy - iy) ** 2)

    aa = 1.4
    in_outer = np.clip((orad - dist_out) / aa + 0.5, 0.0, 1.0)
    out_inner = np.clip((dist_in - irad) / aa + 0.5, 0.0, 1.0)
    crescent = in_outer * out_inner

    # Clip crescent cleanly from upper-left tip (~ -114 deg) clockwise to lower-left heel (~ 134 deg)
    ang = np.degrees(np.arctan2(yy - oy, xx - ox))
    tip_cut = np.clip((ang - (-116.0)) / 1.5, 0.0, 1.0)
    heel_cut = np.clip((134.0 - ang) / 1.5, 0.0, 1.0)
    blade = crescent * tip_cut * heel_cut

    mask = Image.fromarray(np.clip(blade * 255.0, 0, 255).astype(np.uint8), "L")
    draw = ImageDraw.Draw(mask)

    # Smooth rounded heel cap right at 132 deg so there is zero notch/spike
    heel_r = orad - size * 0.022
    hx = ox + math.cos(math.radians(132.0)) * heel_r
    hy = oy + math.sin(math.radians(132.0)) * heel_r
    r_heel = size * 0.022
    draw.ellipse([hx - r_heel, hy - r_heel, hx + r_heel, hy + r_heel], fill=255)

    # Smooth tang connecting heel down-left along 135 deg into handle collar
    h_angle = math.radians(135.0)
    ux, uy = math.cos(h_angle), math.sin(h_angle)
    px, py = -uy, ux

    tang_len = size * 0.038
    tx, ty = hx + ux * tang_len, hy + uy * tang_len
    tw = size * 0.017
    draw.polygon([
        (hx + px * tw, hy + py * tw),
        (hx - px * tw, hy - py * tw),
        (tx - px * tw, ty - py * tw),
        (tx + px * tw, ty + py * tw),
    ], fill=255)

    # Small guard ring at base of handle
    rw = size * 0.030
    rl = size * 0.011
    draw.polygon([
        (tx - ux * rl + px * rw, ty - uy * rl + py * rw),
        (tx - ux * rl - px * rw, ty - uy * rl - py * rw),
        (tx + ux * rl - px * rw, ty + uy * rl - py * rw),
        (tx + ux * rl + px * rw, ty + uy * rl + py * rw),
    ], fill=255)

    # Turned sickle handle pointing down-left at 135 deg
    start_x = tx + ux * rl * 0.6
    start_y = ty + uy * rl * 0.6
    handle_len = size * 0.135
    end_x = start_x + ux * handle_len
    end_y = start_y + uy * handle_len

    w0 = size * 0.021
    w1 = size * 0.033
    draw.polygon([
        (start_x + px * w0, start_y + py * w0),
        (start_x - px * w0, start_y - py * w0),
        (end_x - px * w1, end_y - py * w1),
        (end_x + px * w1, end_y + py * w1),
    ], fill=255)

    r_cap = w1 * 1.02
    draw.ellipse([end_x - r_cap, end_y - r_cap, end_x + r_cap, end_y + r_cap], fill=255)

    return mask


def build_hammer_mask(size):
    """Creates a crisp supersampled alpha mask for the diagonal Soviet hammer."""
    cx = cy = size / 2.0
    mask = Image.new("L", (size, size), 0)
    draw = ImageDraw.Draw(mask)

    angle = math.radians(45.0)
    hx_c, hy_c = cx + size * 0.005, cy + size * 0.005

    def to_world(pts):
        return [rot_pt(hx_c + x * size, hy_c + y * size, hx_c, hy_c, angle) for x, y in pts]

    # Shaft: from head center down-right to butt
    shaft = to_world([
        (-0.205, -0.025),
        (0.340, -0.031),
        (0.352, -0.022),
        (0.352, 0.022),
        (0.340, 0.031),
        (-0.205, 0.025),
    ])
    draw.polygon(shaft, fill=255)

    # Heavy iconic hammer head near upper-left
    head = to_world([
        (-0.245, 0.095),
        (-0.115, 0.095),
        (-0.115, -0.048),
        (-0.140, -0.145),
        (-0.195, -0.150),
        (-0.245, -0.055),
    ])
    draw.polygon(head, fill=255)

    return mask


def render_metallic_gold(mask, size):
    """Renders a 3D bevelled metallic gold RGBA layer from a binary/antialiased mask."""
    arr_m = np.asarray(mask, dtype=np.float64) / 255.0

    xs = np.linspace(0.0, 1.0, size)[None, :]
    ys = np.linspace(0.0, 1.0, size)[:, None]
    t = np.clip(0.55 * xs + 0.45 * ys, 0.0, 1.0)

    hi = np.array(GOLD_HI, dtype=np.float64)
    mid = np.array(GOLD, dtype=np.float64)
    lo = np.array(GOLD_LO, dtype=np.float64)

    rgb = np.where(
        t[..., None] < 0.48,
        hi * (1.0 - t[..., None] / 0.48) + mid * (t[..., None] / 0.48),
        mid * (1.0 - (t[..., None] - 0.48) / 0.52) + lo * ((t[..., None] - 0.48) / 0.52),
    )

    blur = np.asarray(mask.filter(ImageFilter.GaussianBlur(size * 0.008)), dtype=np.float64) / 255.0
    shift = max(2, int(size * 0.007))
    hl = np.zeros_like(blur)
    hl[shift:, shift:] = blur[:-shift, :-shift]
    sh = np.zeros_like(blur)
    sh[:-shift, :-shift] = blur[shift:, shift:]

    bevel = (blur - hl) * 0.9 - (blur - sh) * 0.75
    rgb = rgb + bevel[..., None] * np.array([105.0, 88.0, 52.0])

    eroded = np.asarray(mask.filter(ImageFilter.MinFilter(5)), dtype=np.float64) / 255.0
    rim = np.clip(arr_m - eroded, 0.0, 1.0)
    rgb = rgb * (1.0 - 0.50 * rim[..., None]) + np.array(GOLD_DARK) * (0.50 * rim[..., None])

    rgba = np.zeros((size, size, 4), dtype=np.uint8)
    rgba[:, :, :3] = np.clip(rgb, 0, 255).astype(np.uint8)
    rgba[:, :, 3] = np.clip(arr_m * 255.0, 0, 255).astype(np.uint8)
    return Image.fromarray(rgba, "RGBA")


def draw_emblem(img, size):
    sickle_mask = build_sickle_mask(size)
    hammer_mask = build_hammer_mask(size)
    combined_mask = ImageChops.lighter(sickle_mask, hammer_mask)

    halo = combined_mask.filter(ImageFilter.GaussianBlur(size * 0.026))
    halo = halo.point(lambda v: int(v * 0.72))
    img.paste(Image.new("RGB", (size, size), (22, 2, 2)), (int(size * 0.010), int(size * 0.014)), halo)

    sickle_layer = render_metallic_gold(sickle_mask, size)
    img.alpha_composite(sickle_layer)

    hammer_shadow_mask = hammer_mask.filter(ImageFilter.GaussianBlur(size * 0.008))
    overlap_shadow = ImageChops.multiply(hammer_shadow_mask, sickle_mask)
    overlap_shadow = overlap_shadow.point(lambda v: int(v * 0.55))
    img.paste(Image.new("RGB", (size, size), (40, 14, 4)), (int(size * 0.006), int(size * 0.008)), overlap_shadow)

    hammer_layer = render_metallic_gold(hammer_mask, size)
    img.alpha_composite(hammer_layer)


def main():
    size = S
    base = radial_red_field(size).convert("RGBA")

    noise = np.random.default_rng(7).normal(0.0, 2.1, (size, size, 1))
    arr = np.asarray(base, dtype=np.float64)[:, :, :3] + noise
    base = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGB").convert("RGBA")

    draw_emblem(base, size)

    xs = np.linspace(-1.0, 1.0, size)[None, :]
    ys = np.linspace(-1.0, 1.0, size)[:, None]
    r = np.sqrt(xs ** 2 + ys ** 2) / math.sqrt(2.0)
    darken = np.clip((r - 0.55) / 0.45, 0.0, 1.0) ** 1.6
    arr = np.asarray(base.convert("RGB"), dtype=np.float64) * (1.0 - 0.42 * darken[..., None])
    base = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGB").convert("RGBA")

    draw_bezel(base, size)

    out = base.convert("RGB").resize((FINAL, FINAL), Image.LANCZOS)
    root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    path = os.path.join(root, "icon.png")
    out.save(path, "PNG", optimize=True)
    print("wrote", path, out.size)


if __name__ == "__main__":
    main()
