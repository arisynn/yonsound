#!/usr/bin/env python3
"""
YonSound Sans — Full Production UI Font Family Generator
========================================================
Generates the 4-weight YonSound Sans OpenType (CFF .otf) UI typeface family:
  - YonSoundSans-Regular.otf   (Weight 400)
  - YonSoundSans-Medium.otf    (Weight 500)
  - YonSoundSans-SemiBold.otf  (Weight 600)
  - YonSoundSans-Bold.otf      (Weight 700)

Design DNA: YonSound Acoustic-Geometric Humanist Sans
  - Harmonized directly with YonSoundWordmark-Regular.otf (y, o, n, s, u, d)
  - Soft corner fillets (fillet radius ~0.16 * stem width)
  - Wide open superellipse bowls (exp ~2.35 outer / 2.25 inner)
  - Subtle oblique ascender top cut (~15 units) on b, d, h, k, l
  - Clean curved descender tails on y, g, j
  - Strictly tabular figures (0–9) with identical advance width per weight
  - Anti-clipping vertical metrics (ascent=960, descent=-250, UPM=1000)
  - Comprehensive GPOS kerning via OpenType feature compiler (feaLib)
  - Strict PostScript/CFF winding order (CCW outer, CW inner holes)

Dependencies: fontTools, shapely, numpy, Pillow
"""

import math
import os
import sys
from pathlib import Path
from typing import Dict, List, Optional, Tuple

import numpy as np
from shapely.affinity import rotate, scale, translate
from shapely.geometry import MultiPolygon, Polygon
from shapely.ops import unary_union

from fontTools.feaLib.builder import addOpenTypeFeaturesFromString
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.areaPen import AreaPen
from fontTools.pens.t2CharStringPen import T2CharStringPen
from fontTools.ttLib import TTFont

# =============================================================================
# 1. GLOBAL METRICS & WEIGHT SPECIFICATIONS
# =============================================================================

UPM = 1000
ASCENT = 960
DESCENT = -250
LINE_GAP = 0

CAP_H = 720.0
ASC_H = 745.0
X_H = 530.0
DESC_Y = -195.0
OV = 15.0        # x-height round overshoot
OV_CAP = 14.0    # cap-height round overshoot

WEIGHTS = [
    {
        "name": "Regular",
        "android_name": "yonsound_sans_regular.otf",
        "filename": "YonSoundSans-Regular.otf",
        "ps_name": "YonSoundSans-Regular",
        "weight_class": 400,
        "sw": 82.0,
        "hw": 75.0,
        "r": 13.0,
        "wscale": 1.00,
        "sb": 46.0,
        "digit_adv": 585,
        "space_adv": 270,
        "fsSelection": 0x00C0,  # USE_TYPO_METRICS | REGULAR
        "macStyle": 0,
        "subfamily": "Regular",
        "typo_subfamily": "Regular",
        "kern_scale": 1.00,
    },
    {
        "name": "Medium",
        "android_name": "yonsound_sans_medium.otf",
        "filename": "YonSoundSans-Medium.otf",
        "ps_name": "YonSoundSans-Medium",
        "weight_class": 500,
        "sw": 102.0,
        "hw": 93.0,
        "r": 16.0,
        "wscale": 1.015,
        "sb": 44.0,
        "digit_adv": 605,
        "space_adv": 280,
        "fsSelection": 0x0080,  # USE_TYPO_METRICS
        "macStyle": 0,
        "subfamily": "Regular",
        "typo_subfamily": "Medium",
        "kern_scale": 1.02,
    },
    {
        "name": "SemiBold",
        "android_name": "yonsound_sans_semibold.otf",
        "filename": "YonSoundSans-SemiBold.otf",
        "ps_name": "YonSoundSans-SemiBold",
        "weight_class": 600,
        "sw": 124.0,
        "hw": 113.0,
        "r": 19.0,
        "wscale": 1.035,
        "sb": 42.0,
        "digit_adv": 625,
        "space_adv": 290,
        "fsSelection": 0x0080,  # USE_TYPO_METRICS
        "macStyle": 0,
        "subfamily": "Regular",
        "typo_subfamily": "SemiBold",
        "kern_scale": 1.05,
    },
    {
        "name": "Bold",
        "android_name": "yonsound_sans_bold.otf",
        "filename": "YonSoundSans-Bold.otf",
        "ps_name": "YonSoundSans-Bold",
        "weight_class": 700,
        "sw": 146.0,
        "hw": 132.0,
        "r": 22.0,
        "wscale": 1.055,
        "sb": 40.0,
        "digit_adv": 645,
        "space_adv": 300,
        "fsSelection": 0x00A0,  # USE_TYPO_METRICS | BOLD
        "macStyle": 1,
        "subfamily": "Bold",
        "typo_subfamily": "Bold",
        "kern_scale": 1.08,
    },
]


# =============================================================================
# 2. YONSOUND VECTOR GEOMETRY ENGINE
# =============================================================================

def U(*geoms):
    """Clean boolean union of Shapely geometries."""
    valid = [g for g in geoms if g is not None and not g.is_empty]
    if not valid:
        return Polygon()
    res = unary_union(valid)
    return res.buffer(0)


def D(base, *cuts):
    """Clean boolean difference."""
    res = base
    for c in cuts:
        if c is not None and not c.is_empty:
            res = res.difference(c)
    return res.buffer(0)


def _eval_cubic(p0, p1, p2, p3, n=24):
    t = np.linspace(0.0, 1.0, n)
    mt = 1.0 - t
    return (
        (mt**3)[:, None] * p0
        + (3 * mt**2 * t)[:, None] * p1
        + (3 * mt * t**2)[:, None] * p2
        + (t**3)[:, None] * p3
    )


def _eval_cubic_deriv(p0, p1, p2, p3, n=24):
    t = np.linspace(0.0, 1.0, n)
    mt = 1.0 - t
    return (
        (3 * mt**2)[:, None] * (p1 - p0)
        + (6 * mt * t)[:, None] * (p2 - p1)
        + (3 * t**2)[:, None] * (p3 - p2)
    )


def filleted_poly(pts, radii, arc_segs=6):
    """Polygon with per-vertex quadratic Bezier soft corner fillets."""
    pts = [np.array(p, dtype=float) for p in pts]
    n = len(pts)
    if isinstance(radii, (int, float)):
        radii = [float(radii)] * n
    out = []
    for i in range(n):
        p_prev = pts[(i - 1) % n]
        p_curr = pts[i]
        p_next = pts[(i + 1) % n]
        r = float(radii[i])
        if r <= 0.1:
            out.append((float(p_curr[0]), float(p_curr[1])))
            continue
        v1 = p_prev - p_curr
        v2 = p_next - p_curr
        l1 = np.linalg.norm(v1)
        l2 = np.linalg.norm(v2)
        if l1 < 1e-6 or l2 < 1e-6:
            out.append((float(p_curr[0]), float(p_curr[1])))
            continue
        u1 = v1 / l1
        u2 = v2 / l2
        dot = float(np.clip(np.dot(u1, u2), -0.9999, 0.9999))
        angle = math.acos(dot)
        if angle > math.pi - 0.02 or angle < 0.02:
            out.append((float(p_curr[0]), float(p_curr[1])))
            continue
        dist = r / math.tan(angle / 2.0)
        max_d = min(l1, l2) * 0.45
        if dist > max_d:
            dist = max_d
        a = p_curr + u1 * dist
        b = p_curr + u2 * dist
        for k in range(arc_segs + 1):
            t = k / arc_segs
            mt = 1.0 - t
            q = mt * mt * a + 2.0 * mt * t * p_curr + t * t * b
            out.append((float(q[0]), float(q[1])))
    return Polygon(out).buffer(0)


def stem_rect(x0, y0, x1, y1, r):
    """Axis-aligned stem or bar with soft corner fillets."""
    if x1 < x0:
        x0, x1 = x1, x0
    if y1 < y0:
        y0, y1 = y1, y0
    return filleted_poly([(x0, y0), (x1, y0), (x1, y1), (x0, y1)], r)


def slanted_stem(x0, y0, x1, y1, r, top_slant=15.0):
    """Signature YonSound ascender stem with gentle oblique top cut (left lower, right higher)."""
    return filleted_poly(
        [(x0, y0), (x1, y0), (x1, y1), (x0, y1 - top_slant)],
        [r, r, r, r],
    )


def diag_bar(x0, y0, x1, y1, width, r, cut="horiz"):
    """Diagonal stroke from (x0,y0) to (x1,y1) with horizontal, vertical, or perpendicular end cuts."""
    dx = x1 - x0
    dy = y1 - y0
    L = math.hypot(dx, dy)
    if L < 1e-6:
        return Polygon()
    if cut == "horiz" and abs(dy) > 1e-4:
        # Horizontal width so perpendicular thickness equals `width`
        hw = (width * L) / abs(dy) * 0.5
        pts = [(x0 - hw, y0), (x0 + hw, y0), (x1 + hw, y1), (x1 - hw, y1)]
    elif cut == "vert" and abs(dx) > 1e-4:
        vw = (width * L) / abs(dx) * 0.5
        pts = [(x0, y0 - vw), (x1, y1 - vw), (x1, y1 + vw), (x0, y0 + vw)]
    else:
        nx = -dy / L * (width * 0.5)
        ny = dx / L * (width * 0.5)
        pts = [(x0 + nx, y0 + ny), (x0 - nx, y0 - ny), (x1 - nx, y1 - ny), (x1 + nx, y1 + ny)]
    return filleted_poly(pts, r)


def superellipse_pts(cx, cy, rx, ry, exp=2.35, n=72):
    th = np.linspace(0, 2 * np.pi, n, endpoint=False)
    ct = np.cos(th)
    st = np.sin(th)
    x = cx + rx * np.sign(ct) * (np.abs(ct) ** (2.0 / exp))
    y = cy + ry * np.sign(st) * (np.abs(st) ** (2.0 / exp))
    return list(zip(x, y))


def superellipse_fill(cx, cy, rx, ry, exp=2.35, n=72):
    return Polygon(superellipse_pts(cx, cy, rx, ry, exp, n)).buffer(0)


def superellipse_ring(cx, cy, rx, ry, sw_x, sw_y, exp_out=2.35, exp_in=2.25):
    outer = superellipse_fill(cx, cy, rx, ry, exp_out, 76)
    irx = max(12.0, rx - sw_x)
    iry = max(12.0, ry - sw_y)
    inner = superellipse_fill(cx, cy, irx, iry, exp_in, 68)
    return outer.difference(inner).buffer(0)


def circle_fill(cx, cy, r, n=48):
    return superellipse_fill(cx, cy, r, r, exp=2.0, n=n)


def circle_ring(cx, cy, r, sw, n=56):
    return superellipse_ring(cx, cy, r, r, sw, sw, exp_out=2.0, exp_in=2.0)


def stroke_cubics(segments, sw_x, sw_y, fillet_r=0.0, n_per_seg=22):
    """Sweep an elliptical nib (sw_x, sw_y) along a connected chain of cubic Beziers."""
    rx = sw_x * 0.5
    ry = sw_y * 0.5
    pts_all = []
    tang_all = []
    for idx, seg in enumerate(segments):
        p0, p1, p2, p3 = [np.array(p, dtype=float) for p in seg]
        pts = _eval_cubic(p0, p1, p2, p3, n_per_seg)
        der = _eval_cubic_deriv(p0, p1, p2, p3, n_per_seg)
        if idx > 0:
            pts = pts[1:]
            der = der[1:]
        pts_all.append(pts)
        tang_all.append(der)
    pts = np.vstack(pts_all)
    der = np.vstack(tang_all)
    norms = np.linalg.norm(der, axis=1, keepdims=True)
    norms = np.where(norms < 1e-6, 1.0, norms)
    t_hat = der / norms
    nx = -t_hat[:, 1]
    ny = t_hat[:, 0]
    denom = np.sqrt((rx * nx) ** 2 + (ry * ny) ** 2)
    denom = np.where(denom < 1e-6, 1.0, denom)
    ox = (rx * rx * nx) / denom
    oy = (ry * ry * ny) / denom

    left = np.column_stack([pts[:, 0] + ox, pts[:, 1] + oy])
    right = np.column_stack([pts[:, 0] - ox, pts[:, 1] - oy])

    quads = []
    for i in range(len(pts) - 1):
        q = Polygon([left[i], left[i + 1], right[i + 1], right[i]]).buffer(0)
        if not q.is_empty:
            quads.append(q)

    if fillet_r > 0:
        for end_idx, sign in [(0, -1.0), (-1, 1.0)]:
            th = t_hat[end_idx] * sign
            l_pt = left[end_idx]
            r_pt = right[end_idx]
            w_len = np.linalg.norm(l_pt - r_pt)
            fr = min(fillet_r, w_len * 0.35)
            p_in_l = l_pt - th * (fr * 1.15)
            p_in_r = r_pt - th * (fr * 1.15)
            cap = filleted_poly([p_in_l, l_pt, r_pt, p_in_r], [0, fr, fr, 0], arc_segs=5)
            if not cap.is_empty:
                quads.append(cap)
    return U(*quads)


def stroke_polyline(pts, sw_x, sw_y, fillet_r=0.0):
    """Sweep elliptical nib along straight polyline segments with rounded joins."""
    segs = []
    for i in range(len(pts) - 1):
        p0 = np.array(pts[i], dtype=float)
        p3 = np.array(pts[i + 1], dtype=float)
        p1 = p0 + (p3 - p0) / 3.0
        p2 = p0 + 2.0 * (p3 - p0) / 3.0
        segs.append((p0, p1, p2, p3))
    parts = [stroke_cubics([s], sw_x, sw_y, fillet_r=fillet_r, n_per_seg=8) for s in segs]
    # Add clean circular/elliptical joins at interior vertices
    for p in pts[1:-1]:
        parts.append(superellipse_fill(p[0], p[1], sw_x * 0.5, sw_y * 0.5, exp=2.0, n=28))
    return U(*parts)


def arc_cubics(cx, cy, rx, ry, a0_deg, a1_deg):
    """Generate list of cubic Bezier segments approximating an elliptical arc from a0 to a1 degrees."""
    total = a1_deg - a0_deg
    n_seg = max(1, int(math.ceil(abs(total) / 75.0)))
    step = math.radians(total / n_seg)
    a_start = math.radians(a0_deg)
    segs = []
    for k in range(n_seg):
        t0 = a_start + k * step
        t1 = t0 + step
        alpha = (4.0 / 3.0) * math.tan((t1 - t0) / 4.0)
        p0 = (cx + rx * math.cos(t0), cy + ry * math.sin(t0))
        p3 = (cx + rx * math.cos(t1), cy + ry * math.sin(t1))
        p1 = (p0[0] - alpha * rx * math.sin(t0), p0[1] + alpha * ry * math.cos(t0))
        p2 = (p3[0] + alpha * rx * math.sin(t1), p3[1] - alpha * ry * math.cos(t1))
        segs.append((p0, p1, p2, p3))
    return segs


def make_arch(x0, x1, y_top, y_join, sw, hw):
    """Smooth YonSound shoulder arch from left stem center to right stem center."""
    mid_x = (x0 + x1) * 0.5 + (x1 - x0) * 0.04
    yc = y_top - hw * 0.5
    segs = [
        ((x0, y_join), (x0 + sw * 0.35, y_top - hw * 0.65), (mid_x - (x1 - x0) * 0.25, yc), (mid_x, yc)),
        ((mid_x, yc), (x1 - (x1 - x0) * 0.14, yc), (x1, y_top - hw * 0.95), (x1, y_join - 35)),
    ]
    return stroke_cubics(segs, sw, hw * 0.96, fillet_r=0, n_per_seg=22)


# =============================================================================
# 3. GLYPH BUILDERS
# =============================================================================

class YonSoundGlyphBuilder:
    def __init__(self, spec: dict):
        self.spec = spec
        self.sw = spec["sw"]
        self.hw = spec["hw"]
        self.r = spec["r"]
        self.ws = spec["wscale"]
        self.sb = spec["sb"]
        self.digit_adv = spec["digit_adv"]

    def W(self, val):
        return val * self.ws

    # -------------------------------------------------------------------------
    # LOWERCASE a-z (Harmonized with YonSoundWordmark-Regular.otf)
    # -------------------------------------------------------------------------
    def build_lowercase(self) -> Dict[str, Tuple[Polygon, float, float]]:
        sw, hw, r = self.sw, self.hw, self.r
        W = self.W
        g = {}

        # o — signature wide superellipse
        ow = W(540)
        g["o"] = (
            superellipse_ring(ow * 0.5, X_H * 0.5, ow * 0.5, X_H * 0.5 + OV, sw, hw, 2.35, 2.25),
            self.sb * 0.78, self.sb * 0.78,
        )

        # n — left stem + smooth arch + right stem
        nw = W(500)
        n_l = stem_rect(0, 0, sw, X_H, r)
        n_r = stem_rect(nw - sw, 0, nw, X_H * 0.66, r)
        n_a = make_arch(sw * 0.55, nw - sw * 0.5, X_H + OV, X_H * 0.67, sw, hw)
        g["n"] = (U(n_l, n_r, n_a), self.sb, self.sb)

        # u — inverted n with clean right stem
        uw = W(500)
        u_l = stem_rect(0, X_H * 0.34, sw, X_H, r)
        u_r = stem_rect(uw - sw, 0, uw, X_H, r)
        u_a = stroke_cubics([
            ((sw * 0.5, X_H * 0.38), (sw * 0.5, hw * 0.85), (uw * 0.24, -OV + hw * 0.5), (uw * 0.46, -OV + hw * 0.5)),
            ((uw * 0.46, -OV + hw * 0.5), (uw * 0.72, -OV + hw * 0.5), (uw - sw * 0.65, hw * 0.7), (uw - sw * 0.45, X_H * 0.36)),
        ], sw, hw * 0.96, fillet_r=0)
        g["u"] = (U(u_l, u_r, u_a), self.sb, self.sb)

        # d — superellipse bowl + slanted YonSound ascender stem
        dw = W(530)
        d_bowl = superellipse_ring((dw - sw * 0.25) * 0.5, X_H * 0.5, (dw - sw * 0.25) * 0.5, X_H * 0.5 + OV, sw, hw, 2.30, 2.20)
        d_stem = slanted_stem(dw - sw, 0, dw, ASC_H, r, top_slant=16.0)
        g["d"] = (U(d_bowl, d_stem), self.sb * 0.78, self.sb)

        # b — mirror of d with YonSound slanted ascender stem
        b_bowl = superellipse_ring(sw * 0.25 + (dw - sw * 0.25) * 0.5, X_H * 0.5, (dw - sw * 0.25) * 0.5, X_H * 0.5 + OV, sw, hw, 2.30, 2.20)
        b_stem = slanted_stem(0, 0, sw, ASC_H, r, top_slant=16.0)
        g["b"] = (U(b_bowl, b_stem), self.sb, self.sb * 0.78)

        # p — descender stem + bowl
        p_stem = stem_rect(0, DESC_Y, sw, X_H, r)
        p_bowl = superellipse_ring(sw * 0.25 + (dw - sw * 0.25) * 0.5, X_H * 0.5, (dw - sw * 0.25) * 0.5, X_H * 0.5 + OV, sw, hw, 2.30, 2.20)
        g["p"] = (U(p_stem, p_bowl), self.sb, self.sb * 0.78)

        # q — bowl + descender stem
        q_bowl = superellipse_ring((dw - sw * 0.25) * 0.5, X_H * 0.5, (dw - sw * 0.25) * 0.5, X_H * 0.5 + OV, sw, hw, 2.30, 2.20)
        q_stem = stem_rect(dw - sw, DESC_Y, dw, X_H, r)
        g["q"] = (U(q_bowl, q_stem), self.sb * 0.78, self.sb)

        # s — acoustic smooth S-curve
        sw_s = W(465)
        s_spine = [
            ((sw_s - sw * 0.42, X_H - 92), (sw_s * 0.78, X_H - 28), (sw_s * 0.64, X_H + OV - hw * 0.48), (sw_s * 0.50, X_H + OV - hw * 0.48)),
            ((sw_s * 0.50, X_H + OV - hw * 0.48), (sw_s * 0.24, X_H + OV - hw * 0.48), (sw * 0.58, X_H - 80), (sw * 0.58, X_H - 148)),
            ((sw * 0.58, X_H - 148), (sw * 0.58, X_H - 218), (sw_s * 0.28, X_H * 0.54), (sw_s * 0.52, X_H * 0.50)),
            ((sw_s * 0.52, X_H * 0.50), (sw_s * 0.78, X_H * 0.45), (sw_s - sw * 0.52, 215), (sw_s - sw * 0.52, 142)),
            ((sw_s - sw * 0.52, 142), (sw_s - sw * 0.52, 58), (sw_s * 0.76, -OV + hw * 0.48), (sw_s * 0.49, -OV + hw * 0.48)),
            ((sw_s * 0.49, -OV + hw * 0.48), (sw_s * 0.28, -OV + hw * 0.48), (sw_s * 0.16, 22), (sw * 0.45, 78)),
        ]
        g["s"] = (stroke_cubics(s_spine, sw * 0.95, hw * 0.92, fillet_r=r * 0.8), self.sb * 0.85, self.sb * 0.85)

        # y — clean V arms + signature YonSound curved tail
        yw = W(510)
        y_left = diag_bar(sw * 0.52, X_H, yw * 0.50, 75, sw * 0.96, r, cut="horiz")
        y_right_arm = diag_bar(yw - sw * 0.52, X_H, yw * 0.50, 75, sw * 0.96, r, cut="horiz")
        # Tail smoothly continuing from right diagonal down to curved YonSound hook
        y_tail = stroke_cubics([
            ((yw * 0.52, 105), (yw * 0.43, -45), (yw * 0.36, DESC_Y + hw * 0.48), (yw * 0.22, DESC_Y + hw * 0.48)),
            ((yw * 0.23, DESC_Y + hw * 0.48), (yw * 0.15, DESC_Y + hw * 0.48), (yw * 0.10, DESC_Y + hw * 0.55), (yw * 0.06, DESC_Y + hw * 0.65)),
        ], sw * 0.95, hw * 0.92, fillet_r=r * 0.75)
        g["y"] = (U(y_left, y_right_arm, y_tail), self.sb * 0.55, self.sb * 0.55)

        # a — friendly humanist two-story 'a' matching YonSound warmth
        aw = W(490)
        a_stem = stem_rect(aw - sw, 0, aw, X_H * 0.66, r)
        a_top = stroke_cubics([
            ((sw * 0.52, X_H - 90), (aw * 0.20, X_H + OV - hw * 0.48), (aw * 0.38, X_H + OV - hw * 0.48), (aw * 0.52, X_H + OV - hw * 0.48)),
            ((aw * 0.52, X_H + OV - hw * 0.48), (aw * 0.76, X_H + OV - hw * 0.48), (aw - sw * 0.5, X_H - 60), (aw - sw * 0.5, X_H * 0.62)),
        ], sw * 0.95, hw * 0.94, fillet_r=r * 0.75)
        # Lower bowl of 'a'
        a_bowl_h = X_H * 0.61
        a_bowl = superellipse_ring((aw - sw * 0.30) * 0.5, a_bowl_h * 0.5 - OV * 0.4, (aw - sw * 0.30) * 0.5, a_bowl_h * 0.5 + OV * 0.6, sw * 0.95, hw * 0.92, 2.30, 2.20)
        g["a"] = (U(a_stem, a_top, a_bowl), self.sb * 0.80, self.sb)

        # c — open superellipse
        cw = W(485)
        c_full = superellipse_ring(cw * 0.54, X_H * 0.5, cw * 0.54, X_H * 0.5 + OV, sw, hw, 2.35, 2.25)
        # Cut open right aperture
        c_cut = Polygon([(cw * 0.54, X_H * 0.5), (cw + 200, X_H * 0.83), (cw + 200, X_H * 0.17)])
        c_body = D(c_full, c_cut)
        # Round aperture terminals subtly by replacing with smooth open cubic stroke
        c_segs = arc_cubics(cw * 0.54, X_H * 0.5, cw * 0.54 - sw * 0.5, X_H * 0.5 + OV - hw * 0.5, 42, 318)
        g["c"] = (stroke_cubics(c_segs, sw, hw, fillet_r=r * 0.75, n_per_seg=20), self.sb * 0.78, self.sb * 0.72)

        # e — open superellipse + crisp horizontal crossbar
        ew = W(515)
        e_rx = ew * 0.5 - sw * 0.5
        e_ry = X_H * 0.5 + OV - hw * 0.5
        e_segs = arc_cubics(ew * 0.5, X_H * 0.5, e_rx, e_ry, 2, 326)
        e_curve = stroke_cubics(e_segs, sw, hw, fillet_r=r * 0.75, n_per_seg=20)
        bar_y = X_H * 0.50
        e_bar = stem_rect(sw * 0.35, bar_y - hw * 0.45, ew - sw * 0.15, bar_y + hw * 0.45, r * 0.5)
        g["e"] = (U(e_curve, e_bar), self.sb * 0.78, self.sb * 0.75)

        # f — graceful humanist ascender arch + crossbar
        fw = W(320)
        f_stem = stem_rect(fw * 0.28, 0, fw * 0.28 + sw, ASC_H - 135, r)
        f_hook = stroke_cubics([
            ((fw * 0.28 + sw * 0.5, ASC_H - 150), (fw * 0.28 + sw * 0.5, ASC_H - hw * 0.4), (fw * 0.58, ASC_H - hw * 0.45), (fw - sw * 0.18, ASC_H - hw * 0.52)),
        ], sw, hw * 0.94, fillet_r=r * 0.7)
        f_bar = stem_rect(0, X_H - hw, fw * 0.92, X_H, r * 0.85)
        g["f"] = (U(f_stem, f_hook, f_bar), self.sb * 0.45, self.sb * 0.40)

        # g — single-story humanist bowl + curved descender tail (harmonizes with d, q, y!)
        gw = W(530)
        g_bowl = superellipse_ring((gw - sw * 0.25) * 0.5, X_H * 0.5, (gw - sw * 0.25) * 0.5, X_H * 0.5 + OV, sw, hw, 2.30, 2.20)
        g_stem = stem_rect(gw - sw, -10, gw, X_H, r)
        g_tail = stroke_cubics([
            ((gw - sw * 0.5, 25), (gw - sw * 0.5, -135), (gw * 0.72, DESC_Y + hw * 0.48), (gw * 0.46, DESC_Y + hw * 0.48)),
            ((gw * 0.46, DESC_Y + hw * 0.48), (gw * 0.24, DESC_Y + hw * 0.48), (gw * 0.12, DESC_Y + hw * 0.72), (sw * 0.55, DESC_Y + hw * 1.15)),
        ], sw, hw * 0.94, fillet_r=r * 0.75)
        g["g"] = (U(g_bowl, g_stem, g_tail), self.sb * 0.78, self.sb)

        # h — slanted ascender stem + n-arch + right stem
        hw_w = W(500)
        h_l = slanted_stem(0, 0, sw, ASC_H, r, top_slant=16.0)
        h_r = stem_rect(hw_w - sw, 0, hw_w, X_H * 0.66, r)
        h_a = make_arch(sw * 0.55, hw_w - sw * 0.5, X_H + OV, X_H * 0.67, sw, hw)
        g["h"] = (U(h_l, h_r, h_a), self.sb, self.sb)

        # i & dotlessi (ı)
        i_stem = stem_rect(0, 0, sw, X_H, r)
        dot_r = sw * 0.60
        i_dot = circle_fill(sw * 0.5, X_H + 88 + dot_r * 0.85, dot_r)
        g["i"] = (U(i_stem, i_dot), self.sb * 1.05, self.sb * 1.05)
        g["dotlessi"] = (i_stem, self.sb * 1.05, self.sb * 1.05)

        # j — curved descender tail + dot
        j_x = W(145)
        j_stem = stem_rect(j_x, 0, j_x + sw, X_H, r)
        j_tail = stroke_cubics([
            ((j_x + sw * 0.5, 20), (j_x + sw * 0.5, -135), (j_x * 0.7, DESC_Y + hw * 0.48), (sw * 0.35, DESC_Y + hw * 0.50)),
        ], sw, hw * 0.94, fillet_r=r * 0.75)
        j_dot = circle_fill(j_x + sw * 0.5, X_H + 88 + dot_r * 0.85, dot_r)
        g["j"] = (U(j_stem, j_tail, j_dot), self.sb * 0.45, self.sb * 1.0)

        # k — slanted ascender stem + clean K diagonals
        kw = W(475)
        k_stem = slanted_stem(0, 0, sw, ASC_H, r, top_slant=16.0)
        k_arm = diag_bar(sw * 0.75, X_H * 0.40, kw - sw * 0.45, X_H, sw * 0.94, r, cut="horiz")
        k_leg = diag_bar(sw * 1.30, X_H * 0.52, kw - sw * 0.45, 0, sw * 0.96, r, cut="horiz")
        g["k"] = (U(k_stem, k_arm, k_leg), self.sb, self.sb * 0.60)

        # l — signature slanted ascender stem
        g["l"] = (slanted_stem(0, 0, sw, ASC_H, r, top_slant=16.0), self.sb * 1.05, self.sb * 1.05)

        # m — three stems + two balanced YonSound arches
        mw = W(795)
        m_mid = mw * 0.5
        m_l = stem_rect(0, 0, sw, X_H, r)
        m_c = stem_rect(m_mid - sw * 0.5, 0, m_mid + sw * 0.5, X_H * 0.66, r)
        m_r = stem_rect(mw - sw, 0, mw, X_H * 0.66, r)
        m_a1 = make_arch(sw * 0.52, m_mid, X_H + OV, X_H * 0.67, sw * 0.96, hw * 0.95)
        m_a2 = make_arch(m_mid + sw * 0.05, mw - sw * 0.5, X_H + OV, X_H * 0.67, sw * 0.96, hw * 0.95)
        g["m"] = (U(m_l, m_c, m_r, m_a1, m_a2), self.sb, self.sb)

        # r — left stem + open acoustic shoulder
        rw = W(330)
        r_stem = stem_rect(0, 0, sw, X_H, r)
        r_arm = stroke_cubics([
            ((sw * 0.55, X_H * 0.64), (sw * 0.90, X_H + OV - hw * 0.55), (rw * 0.64, X_H + OV - hw * 0.48), (rw - sw * 0.12, X_H + OV - hw * 0.54)),
        ], sw, hw * 0.95, fillet_r=r * 0.75)
        g["r"] = (U(r_stem, r_arm), self.sb, self.sb * 0.45)

        # t — crisp stem + rounded bottom curve + crossbar
        tw = W(330)
        tx = tw * 0.28
        t_stem = slanted_stem(tx, 125, tx + sw, ASC_H - 75, r, top_slant=14.0)
        t_foot = stroke_cubics([
            ((tx + sw * 0.5, 145), (tx + sw * 0.5, -OV + hw * 0.52), (tx + sw * 1.15, -OV + hw * 0.48), (tw - sw * 0.15, -OV + hw * 0.55)),
        ], sw, hw * 0.94, fillet_r=r * 0.75)
        t_bar = stem_rect(0, X_H - hw, tw * 0.95, X_H, r * 0.85)
        g["t"] = (U(t_stem, t_foot, t_bar), self.sb * 0.45, self.sb * 0.50)

        # v — clean balanced diagonal V
        vw = W(490)
        v_l = diag_bar(sw * 0.52, X_H, vw * 0.50, 0, sw * 0.96, r, cut="horiz")
        v_r = diag_bar(vw - sw * 0.52, X_H, vw * 0.50, 0, sw * 0.96, r, cut="horiz")
        g["v"] = (U(v_l, v_r), self.sb * 0.55, self.sb * 0.55)

        # w — balanced four-stroke W
        ww = W(735)
        w1 = diag_bar(sw * 0.50, X_H, ww * 0.25, 0, sw * 0.92, r, cut="horiz")
        w2 = diag_bar(ww * 0.25, 0, ww * 0.50, X_H * 0.94, sw * 0.90, r, cut="horiz")
        w3 = diag_bar(ww * 0.50, X_H * 0.94, ww * 0.75, 0, sw * 0.90, r, cut="horiz")
        w4 = diag_bar(ww * 0.75, 0, ww - sw * 0.50, X_H, sw * 0.92, r, cut="horiz")
        g["w"] = (U(w1, w2, w3, w4), self.sb * 0.55, self.sb * 0.55)

        # x — clean crossing diagonals
        xw = W(480)
        x1 = diag_bar(sw * 0.52, X_H, xw - sw * 0.52, 0, sw * 0.96, r, cut="horiz")
        x2 = diag_bar(xw - sw * 0.52, X_H, sw * 0.52, 0, sw * 0.96, r, cut="horiz")
        g["x"] = (U(x1, x2), self.sb * 0.60, self.sb * 0.60)

        # z — top bar + diagonal + bottom bar
        zw = W(455)
        z_top = stem_rect(10, X_H - hw, zw - 10, X_H, r)
        z_bot = stem_rect(10, 0, zw - 10, hw, r)
        z_diag = diag_bar(zw - sw * 0.65, X_H - hw * 0.25, sw * 0.65, hw * 0.25, sw * 0.95, r * 0.5, cut="horiz")
        g["z"] = (U(z_top, z_bot, z_diag), self.sb * 0.78, self.sb * 0.78)

        return g

    # -------------------------------------------------------------------------
    # UPPERCASE A-Z
    # -------------------------------------------------------------------------
    def build_uppercase(self) -> Dict[str, Tuple[Polygon, float, float]]:
        sw = self.sw * 1.04
        hw = self.hw * 1.02
        r = self.r * 1.05
        W = self.W
        g = {}

        # A
        aw = W(645)
        a_l = diag_bar(sw * 0.54, 0, aw * 0.50, CAP_H, sw * 0.96, r, cut="horiz")
        a_r = diag_bar(aw - sw * 0.54, 0, aw * 0.50, CAP_H, sw * 0.96, r, cut="horiz")
        a_bar = stem_rect(aw * 0.18, CAP_H * 0.29, aw * 0.82, CAP_H * 0.29 + hw * 0.94, r * 0.5)
        g["A"] = (U(a_l, a_r, a_bar), self.sb * 0.45, self.sb * 0.45)

        # B
        bw = W(595)
        b_stem = stem_rect(0, 0, sw, CAP_H, r)
        mid_y = CAP_H * 0.525
        # Upper bowl
        b_top_segs = [
            ((sw * 0.5, CAP_H - hw * 0.5), (bw * 0.62, CAP_H - hw * 0.5), (bw * 0.68, CAP_H - hw * 0.5), (bw * 0.72, CAP_H - hw * 0.5)),
            ((bw * 0.72, CAP_H - hw * 0.5), (bw * 0.93 - sw * 0.5, CAP_H - hw * 0.5), (bw * 0.93 - sw * 0.5, mid_y + hw * 0.3), (bw * 0.70, mid_y)),
            ((bw * 0.70, mid_y), (bw * 0.52, mid_y), (sw * 0.5, mid_y), (sw * 0.5, mid_y)),
        ]
        # Lower bowl (slightly wider for optical stability)
        b_bot_segs = [
            ((sw * 0.5, mid_y), (bw * 0.65, mid_y), (bw * 0.74, mid_y), (bw * 0.76, mid_y)),
            ((bw * 0.76, mid_y), (bw - sw * 0.5, mid_y), (bw - sw * 0.5, hw * 0.5), (bw * 0.74, hw * 0.5)),
            ((bw * 0.74, hw * 0.5), (bw * 0.50, hw * 0.5), (sw * 0.5, hw * 0.5), (sw * 0.5, hw * 0.5)),
        ]
        g["B"] = (U(b_stem, stroke_cubics(b_top_segs, sw, hw * 0.95), stroke_cubics(b_bot_segs, sw, hw * 0.95)), self.sb, self.sb * 0.85)

        # C
        cw = W(645)
        c_segs = arc_cubics(cw * 0.53, CAP_H * 0.5, cw * 0.53 - sw * 0.5, CAP_H * 0.5 + OV_CAP - hw * 0.5, 40, 320)
        g["C"] = (stroke_cubics(c_segs, sw, hw, fillet_r=r * 0.8, n_per_seg=22), self.sb * 0.82, self.sb * 0.72)

        # D
        dw = W(640)
        d_stem = stem_rect(0, 0, sw, CAP_H, r)
        d_curve = stroke_cubics([
            ((sw * 0.5, CAP_H - hw * 0.5), (dw * 0.52, CAP_H - hw * 0.5), (dw - sw * 0.5, CAP_H - 95), (dw - sw * 0.5, CAP_H * 0.5)),
            ((dw - sw * 0.5, CAP_H * 0.5), (dw - sw * 0.5, 95), (dw * 0.52, hw * 0.5), (sw * 0.5, hw * 0.5)),
        ], sw, hw, fillet_r=0, n_per_seg=26)
        g["D"] = (U(d_stem, d_curve), self.sb, self.sb * 0.82)

        # E
        ew = W(540)
        e_stem = stem_rect(0, 0, sw, CAP_H, r)
        e_top = stem_rect(0, CAP_H - hw, ew, CAP_H, r)
        e_mid = stem_rect(0, CAP_H * 0.50 - hw * 0.45, ew * 0.86, CAP_H * 0.50 + hw * 0.45, r)
        e_bot = stem_rect(0, 0, ew, hw, r)
        g["E"] = (U(e_stem, e_top, e_mid, e_bot), self.sb, self.sb * 0.85)

        # F
        fw = W(515)
        f_stem = stem_rect(0, 0, sw, CAP_H, r)
        f_top = stem_rect(0, CAP_H - hw, fw, CAP_H, r)
        f_mid = stem_rect(0, CAP_H * 0.48 - hw * 0.45, fw * 0.84, CAP_H * 0.48 + hw * 0.45, r)
        g["F"] = (U(f_stem, f_top, f_mid), self.sb, self.sb * 0.65)

        # G
        gw = W(670)
        g_segs = arc_cubics(gw * 0.51, CAP_H * 0.5, gw * 0.51 - sw * 0.5, CAP_H * 0.5 + OV_CAP - hw * 0.5, 42, 345)
        g_arc = stroke_cubics(g_segs, sw, hw, fillet_r=r * 0.8, n_per_seg=22)
        g_spur = stem_rect(gw - sw * 1.05, 0, gw - sw * 0.05, CAP_H * 0.50, r)
        g_bar = stem_rect(gw * 0.52, CAP_H * 0.50 - hw, gw - sw * 0.05, CAP_H * 0.50, r)
        g["G"] = (U(g_arc, g_spur, g_bar), self.sb * 0.82, self.sb * 0.85)

        # H
        hw_w = W(640)
        h_l = stem_rect(0, 0, sw, CAP_H, r)
        h_r = stem_rect(hw_w - sw, 0, hw_w, CAP_H, r)
        h_b = stem_rect(0, CAP_H * 0.50 - hw * 0.45, hw_w, CAP_H * 0.50 + hw * 0.45, r * 0.5)
        g["H"] = (U(h_l, h_r, h_b), self.sb, self.sb)

        # I
        g["I"] = (stem_rect(0, 0, sw, CAP_H, r), self.sb * 1.1, self.sb * 1.1)

        # J
        jw = W(435)
        j_stem = stem_rect(jw - sw, 195, jw, CAP_H, r)
        j_hook = stroke_cubics([
            ((jw - sw * 0.5, 215), (jw - sw * 0.5, 35), (jw * 0.72, -OV_CAP + hw * 0.5), (jw * 0.44, -OV_CAP + hw * 0.5)),
            ((jw * 0.44, -OV_CAP + hw * 0.5), (jw * 0.22, -OV_CAP + hw * 0.5), (sw * 0.65, 25), (sw * 0.48, 105)),
        ], sw, hw, fillet_r=r * 0.8)
        g["J"] = (U(j_stem, j_hook), self.sb * 0.65, self.sb)

        # K
        kw = W(600)
        k_stem = stem_rect(0, 0, sw, CAP_H, r)
        k_arm = diag_bar(sw * 0.72, CAP_H * 0.40, kw - sw * 0.48, CAP_H, sw * 0.96, r, cut="horiz")
        k_leg = diag_bar(sw * 1.40, CAP_H * 0.50, kw - sw * 0.45, 0, sw * 0.98, r, cut="horiz")
        g["K"] = (U(k_stem, k_arm, k_leg), self.sb, self.sb * 0.55)

        # L
        lw = W(505)
        g["L"] = (U(stem_rect(0, 0, sw, CAP_H, r), stem_rect(0, 0, lw, hw, r)), self.sb, self.sb * 0.55)

        # M
        mw = W(785)
        m_l = stem_rect(0, 0, sw * 0.96, CAP_H, r)
        m_r = stem_rect(mw - sw * 0.96, 0, mw, CAP_H, r)
        m_d1 = diag_bar(sw * 0.55, CAP_H, mw * 0.50, 48, sw * 0.90, r * 0.6, cut="horiz")
        m_d2 = diag_bar(mw - sw * 0.55, CAP_H, mw * 0.50, 48, sw * 0.90, r * 0.6, cut="horiz")
        g["M"] = (U(m_l, m_r, m_d1, m_d2), self.sb, self.sb)

        # N
        nw = W(655)
        n_l = stem_rect(0, 0, sw * 0.96, CAP_H, r)
        n_r = stem_rect(nw - sw * 0.96, 0, nw, CAP_H, r)
        n_d = diag_bar(sw * 0.55, CAP_H, nw - sw * 0.55, 0, sw * 0.94, r * 0.6, cut="horiz")
        g["N"] = (U(n_l, n_r, n_d), self.sb, self.sb)

        # O — wide YonSound superellipse
        ow = W(710)
        g["O"] = (
            superellipse_ring(ow * 0.5, CAP_H * 0.5, ow * 0.5, CAP_H * 0.5 + OV_CAP, sw, hw, 2.38, 2.28),
            self.sb * 0.78, self.sb * 0.78,
        )

        # P
        pw = W(575)
        p_stem = stem_rect(0, 0, sw, CAP_H, r)
        py_mid = CAP_H * 0.43
        p_bowl = stroke_cubics([
            ((sw * 0.5, CAP_H - hw * 0.5), (pw * 0.62, CAP_H - hw * 0.5), (pw * 0.72, CAP_H - hw * 0.5), (pw * 0.72, CAP_H - hw * 0.5)),
            ((pw * 0.72, CAP_H - hw * 0.5), (pw - sw * 0.5, CAP_H - hw * 0.5), (pw - sw * 0.5, py_mid), (pw * 0.72, py_mid)),
            ((pw * 0.72, py_mid), (pw * 0.50, py_mid), (sw * 0.5, py_mid), (sw * 0.5, py_mid)),
        ], sw, hw * 0.96)
        g["P"] = (U(p_stem, p_bowl), self.sb, self.sb * 0.72)

        # Q — O + crisp YonSound diagonal tail
        q_ring = superellipse_ring(ow * 0.5, CAP_H * 0.5, ow * 0.5, CAP_H * 0.5 + OV_CAP, sw, hw, 2.38, 2.28)
        q_tail = diag_bar(ow * 0.62, 165, ow * 0.96, -75, sw * 0.88, r * 0.85, cut="horiz")
        g["Q"] = (U(q_ring, q_tail), self.sb * 0.78, self.sb * 0.75)

        # R — P + balanced diagonal leg
        rw = W(595)
        r_stem = stem_rect(0, 0, sw, CAP_H, r)
        ry_mid = CAP_H * 0.44
        r_bowl = stroke_cubics([
            ((sw * 0.5, CAP_H - hw * 0.5), (rw * 0.60, CAP_H - hw * 0.5), (rw * 0.68, CAP_H - hw * 0.5), (rw * 0.68, CAP_H - hw * 0.5)),
            ((rw * 0.68, CAP_H - hw * 0.5), (rw * 0.96 - sw * 0.5, CAP_H - hw * 0.5), (rw * 0.96 - sw * 0.5, ry_mid), (rw * 0.68, ry_mid)),
            ((rw * 0.68, ry_mid), (rw * 0.45, ry_mid), (sw * 0.5, ry_mid), (sw * 0.5, ry_mid)),
        ], sw, hw * 0.96)
        r_leg = diag_bar(rw * 0.56, ry_mid + 10, rw - sw * 0.45, 0, sw * 0.96, r, cut="horiz")
        g["R"] = (U(r_stem, r_bowl, r_leg), self.sb, self.sb * 0.65)

        # S
        sw_S = W(570)
        S_spine = [
            ((sw_S - sw * 0.48, CAP_H - 115), (sw_S * 0.78, CAP_H - 35), (sw_S * 0.64, CAP_H + OV_CAP - hw * 0.48), (sw_S * 0.50, CAP_H + OV_CAP - hw * 0.48)),
            ((sw_S * 0.50, CAP_H + OV_CAP - hw * 0.48), (sw_S * 0.24, CAP_H + OV_CAP - hw * 0.48), (sw * 0.62, CAP_H - 95), (sw * 0.62, CAP_H - 185)),
            ((sw * 0.62, CAP_H - 185), (sw * 0.62, CAP_H - 275), (sw_S * 0.28, CAP_H * 0.54), (sw_S * 0.52, CAP_H * 0.50)),
            ((sw_S * 0.52, CAP_H * 0.50), (sw_S * 0.78, CAP_H * 0.45), (sw_S - sw * 0.55, 290), (sw_S - sw * 0.55, 195)),
            ((sw_S - sw * 0.55, 195), (sw_S - sw * 0.55, 78), (sw_S * 0.76, -OV_CAP + hw * 0.48), (sw_S * 0.49, -OV_CAP + hw * 0.48)),
            ((sw_S * 0.49, -OV_CAP + hw * 0.48), (sw_S * 0.26, -OV_CAP + hw * 0.48), (sw_S * 0.14, 30), (sw * 0.48, 105)),
        ]
        g["S"] = (stroke_cubics(S_spine, sw * 0.96, hw * 0.94, fillet_r=r * 0.8), self.sb * 0.82, self.sb * 0.82)

        # T
        tw = W(580)
        g["T"] = (
            U(stem_rect(0, CAP_H - hw, tw, CAP_H, r), stem_rect(tw * 0.5 - sw * 0.5, 0, tw * 0.5 + sw * 0.5, CAP_H, r)),
            self.sb * 0.45, self.sb * 0.45,
        )

        # U
        uw = W(640)
        u_l = stem_rect(0, 225, sw, CAP_H, r)
        u_r = stem_rect(uw - sw, 225, uw, CAP_H, r)
        u_bot = stroke_cubics([
            ((sw * 0.5, 245), (sw * 0.5, 45), (uw * 0.24, -OV_CAP + hw * 0.5), (uw * 0.5, -OV_CAP + hw * 0.5)),
            ((uw * 0.5, -OV_CAP + hw * 0.5), (uw * 0.76, -OV_CAP + hw * 0.5), (uw - sw * 0.5, 45), (uw - sw * 0.5, 245)),
        ], sw, hw)
        g["U"] = (U(u_l, u_r, u_bot), self.sb, self.sb)

        # V
        vw = W(625)
        g["V"] = (
            U(diag_bar(sw * 0.54, CAP_H, vw * 0.50, 0, sw * 0.96, r, cut="horiz"),
              diag_bar(vw - sw * 0.54, CAP_H, vw * 0.50, 0, sw * 0.96, r, cut="horiz")),
            self.sb * 0.45, self.sb * 0.45,
        )

        # W
        ww = W(875)
        g["W"] = (
            U(diag_bar(sw * 0.52, CAP_H, ww * 0.25, 0, sw * 0.92, r, cut="horiz"),
              diag_bar(ww * 0.25, 0, ww * 0.50, CAP_H * 0.94, sw * 0.90, r, cut="horiz"),
              diag_bar(ww * 0.50, CAP_H * 0.94, ww * 0.75, 0, sw * 0.90, r, cut="horiz"),
              diag_bar(ww * 0.75, 0, ww - sw * 0.52, CAP_H, sw * 0.92, r, cut="horiz")),
            self.sb * 0.45, self.sb * 0.45,
        )

        # X
        xw = W(605)
        g["X"] = (
            U(diag_bar(sw * 0.54, CAP_H, xw - sw * 0.54, 0, sw * 0.96, r, cut="horiz"),
              diag_bar(xw - sw * 0.54, CAP_H, sw * 0.54, 0, sw * 0.96, r, cut="horiz")),
            self.sb * 0.50, self.sb * 0.50,
        )

        # Y
        yw = W(615)
        g["Y"] = (
            U(diag_bar(sw * 0.54, CAP_H, yw * 0.50, CAP_H * 0.44, sw * 0.96, r, cut="horiz"),
              diag_bar(yw - sw * 0.54, CAP_H, yw * 0.50, CAP_H * 0.44, sw * 0.96, r, cut="horiz"),
              stem_rect(yw * 0.50 - sw * 0.5, 0, yw * 0.50 + sw * 0.5, CAP_H * 0.48, r)),
            self.sb * 0.40, self.sb * 0.40,
        )

        # Z
        zw = W(565)
        g["Z"] = (
            U(stem_rect(0, CAP_H - hw, zw, CAP_H, r),
              stem_rect(0, 0, zw, hw, r),
              diag_bar(zw - sw * 0.65, CAP_H - hw * 0.25, sw * 0.65, hw * 0.25, sw * 0.96, r * 0.5, cut="horiz")),
            self.sb * 0.78, self.sb * 0.78,
        )

        return g

    # -------------------------------------------------------------------------
    # TABULAR DIGITS 0-9 (Strictly identical advance width = self.digit_adv)
    # -------------------------------------------------------------------------
    def build_digits(self) -> Dict[str, Tuple[Polygon, float, float]]:
        sw = self.sw * 1.00
        hw = self.hw * 0.98
        r = self.r * 1.00
        H = CAP_H
        g = {}

        # 0 — superellipse oval
        w0 = self.W(495)
        g["zero"] = superellipse_ring(w0 * 0.5, H * 0.5, w0 * 0.5, H * 0.5 + OV_CAP, sw, hw, 2.38, 2.28)

        # 1 — clean stem + subtle angled flag + optional clean base? Keep crisp humanist UI 1
        w1 = self.W(315)
        one_stem = stem_rect(w1 * 0.52, 0, w1 * 0.52 + sw, H, r)
        one_flag = D(diag_bar(w1 * 0.52 + sw * 0.35, H - hw * 0.52, 0, H - 165, hw * 0.94, r * 0.8, cut="perp"), stem_rect(-100, H, w1 + 200, H + 200, 0))
        one_base = stem_rect(25, 0, w1 + 25, hw * 0.94, r)
        g["one"] = U(one_stem, one_flag, one_base)

        # 2 — smooth top arch + clean diagonal + crisp baseline bar
        w2 = self.W(485)
        two_curve = stroke_cubics([
            ((sw * 0.55, H - 185), (sw * 0.55, H - 40), (w2 * 0.28, H + OV_CAP - hw * 0.5), (w2 * 0.52, H + OV_CAP - hw * 0.5)),
            ((w2 * 0.52, H + OV_CAP - hw * 0.5), (w2 * 0.80, H + OV_CAP - hw * 0.5), (w2 - sw * 0.52, H - 65), (w2 - sw * 0.52, H - 185)),
            ((w2 - sw * 0.52, H - 185), (w2 - sw * 0.52, H - 305), (w2 * 0.42, 235), (sw * 0.70, hw * 0.55)),
        ], sw, hw, fillet_r=r * 0.8)
        two_bot = stem_rect(12, 0, w2 - 8, hw, r)
        g["two"] = U(two_curve, two_bot)

        # 3 — balanced double open bowls
        w3 = self.W(485)
        mid3 = H * 0.53
        three_segs = [
            ((sw * 0.60, H - 135), (w3 * 0.22, H + OV_CAP - hw * 0.5), (w3 * 0.38, H + OV_CAP - hw * 0.5), (w3 * 0.50, H + OV_CAP - hw * 0.5)),
            ((w3 * 0.50, H + OV_CAP - hw * 0.5), (w3 * 0.78, H + OV_CAP - hw * 0.5), (w3 - sw * 0.62, H - 65), (w3 - sw * 0.62, H - 165)),
            ((w3 - sw * 0.62, H - 165), (w3 - sw * 0.62, mid3 + 35), (w3 * 0.72, mid3), (w3 * 0.42, mid3)),
        ]
        three_bot = [
            ((w3 * 0.42, mid3), (w3 * 0.76, mid3), (w3 - sw * 0.52, mid3 - 40), (w3 - sw * 0.52, 195)),
            ((w3 - sw * 0.52, 195), (w3 - sw * 0.52, 65), (w3 * 0.78, -OV_CAP + hw * 0.5), (w3 * 0.48, -OV_CAP + hw * 0.5)),
            ((w3 * 0.48, -OV_CAP + hw * 0.5), (w3 * 0.26, -OV_CAP + hw * 0.5), (w3 * 0.14, 30), (sw * 0.50, 115)),
        ]
        g["three"] = U(stroke_cubics(three_segs, sw * 0.96, hw * 0.94, fillet_r=r * 0.8),
                       stroke_cubics(three_bot, sw * 0.96, hw * 0.94, fillet_r=r * 0.8))

        # 4 — open/closed crisp UI 4
        w4 = self.W(510)
        four_stem = stem_rect(w4 * 0.66, 0, w4 * 0.66 + sw, H, r)
        four_bar = stem_rect(0, H * 0.26, w4, H * 0.26 + hw, r)
        four_diag = diag_bar(w4 * 0.66 + sw * 0.30, H, sw * 0.48, H * 0.26 + hw * 0.2, sw * 0.92, r * 0.7, cut="horiz")
        g["four"] = U(four_stem, four_bar, four_diag)

        # 5 — top bar + vertical stem + wide round lower belly
        w5 = self.W(485)
        five_top = stem_rect(w5 * 0.12, H - hw, w5 - 15, H, r)
        five_stem = stem_rect(w5 * 0.12, H * 0.50, w5 * 0.12 + sw * 0.94, H, r)
        five_belly = stroke_cubics([
            ((w5 * 0.12 + sw * 0.45, H * 0.52), (w5 * 0.28, H * 0.60), (w5 * 0.44, H * 0.62), (w5 * 0.54, H * 0.62)),
            ((w5 * 0.54, H * 0.62), (w5 * 0.82, H * 0.62), (w5 - sw * 0.50, H * 0.48), (w5 - sw * 0.50, H * 0.29)),
            ((w5 - sw * 0.50, H * 0.29), (w5 - sw * 0.50, 70), (w5 * 0.78, -OV_CAP + hw * 0.5), (w5 * 0.48, -OV_CAP + hw * 0.5)),
            ((w5 * 0.48, -OV_CAP + hw * 0.5), (w5 * 0.24, -OV_CAP + hw * 0.5), (w5 * 0.12, 30), (sw * 0.45, 110)),
        ], sw * 0.96, hw * 0.94, fillet_r=r * 0.8)
        g["five"] = U(five_top, five_stem, five_belly)

        # 6 — smooth upper curve + wide superellipse lower bowl
        w6 = self.W(500)
        six_bowl = superellipse_ring(w6 * 0.50, H * 0.30, w6 * 0.50, H * 0.30 + OV_CAP, sw * 0.96, hw * 0.94, 2.30, 2.20)
        six_top = stroke_cubics([
            ((sw * 0.50, H * 0.30), (sw * 0.50, H * 0.66), (w6 * 0.22, H + OV_CAP - hw * 0.5), (w6 * 0.56, H + OV_CAP - hw * 0.5)),
            ((w6 * 0.56, H + OV_CAP - hw * 0.5), (w6 * 0.74, H + OV_CAP - hw * 0.5), (w6 * 0.84, H - 35), (w6 * 0.88, H - 72)),
        ], sw * 0.96, hw * 0.94, fillet_r=r * 0.8)
        g["six"] = U(six_bowl, six_top)

        # 7 — crisp top bar + smooth diagonal down
        w7 = self.W(465)
        seven_top = stem_rect(0, H - hw, w7, H, r)
        seven_diag = diag_bar(w7 - sw * 0.58, H - hw * 0.25, w7 * 0.30, 0, sw * 0.96, r, cut="horiz")
        g["seven"] = U(seven_top, seven_diag)

        # 8 — stacked superellipse bowls (upper slightly narrower)
        w8 = self.W(505)
        mid8 = H * 0.53
        eight_top = superellipse_ring(w8 * 0.50, (H + mid8) * 0.5 - 6, w8 * 0.46, (H - mid8) * 0.5 + OV_CAP + 20, sw * 0.92, hw * 0.88, 2.25, 2.15)
        eight_bot = superellipse_ring(w8 * 0.50, mid8 * 0.5 - 4, w8 * 0.50, mid8 * 0.5 + OV_CAP + 16, sw * 0.96, hw * 0.92, 2.30, 2.20)
        g["eight"] = U(eight_top, eight_bot)

        # 9 — rotated 6!
        g["nine"] = rotate(g["six"], 180, origin=(w6 * 0.50, H * 0.50))

        # Return with fixed tabular advance marker (None -> centered in digit_adv)
        return {k: (v, None, None) for k, v in g.items()}

    # -------------------------------------------------------------------------
    # PUNCTUATION, UI SYMBOLS & CURRENCY
    # -------------------------------------------------------------------------
    def build_punctuation_and_symbols(self) -> Dict[str, Tuple[Polygon, float, float]]:
        sw, hw, r = self.sw, self.hw, self.r
        W = self.W
        g = {}
        dot_r = sw * 0.64

        # period, comma, colon, semicolon, middle dot, bullet, ellipsis
        g["period"] = (circle_fill(dot_r, dot_r, dot_r), self.sb * 0.9, self.sb * 0.9)
        comma_dot = circle_fill(dot_r, dot_r, dot_r)
        comma_tail = stroke_cubics([
            ((dot_r * 1.45, dot_r * 0.9), (dot_r * 1.45, -40), (dot_r * 0.9, -110), (dot_r * 0.15, -135)),
        ], sw * 0.65, sw * 0.60, fillet_r=r * 0.5)
        g["comma"] = (U(comma_dot, comma_tail), self.sb * 0.9, self.sb * 0.9)

        g["colon"] = (U(circle_fill(dot_r, dot_r, dot_r), circle_fill(dot_r, X_H * 0.72, dot_r)), self.sb * 1.0, self.sb * 1.0)
        g["semicolon"] = (U(g["comma"][0], circle_fill(dot_r, X_H * 0.72, dot_r)), self.sb * 1.0, self.sb * 1.0)
        g["periodcentered"] = (circle_fill(dot_r, X_H * 0.50, dot_r * 0.95), self.sb * 1.1, self.sb * 1.1)
        g["bullet"] = (circle_fill(sw * 1.15, X_H * 0.52, sw * 1.15), self.sb * 1.1, self.sb * 1.1)

        el_sp = dot_r * 2.0 + W(95)
        g["ellipsis"] = (
            U(circle_fill(dot_r, dot_r, dot_r),
              circle_fill(dot_r + el_sp, dot_r, dot_r),
              circle_fill(dot_r + el_sp * 2, dot_r, dot_r)),
            self.sb * 0.9, self.sb * 0.9,
        )

        # ! and ¡
        ex_stem = filleted_poly([
            (sw * 0.14, 195), (sw * 0.86, 195), (sw * 1.02, CAP_H), (-sw * 0.02, CAP_H)
        ], r * 0.8)
        ex_dot = circle_fill(sw * 0.5, dot_r, dot_r)
        g["exclam"] = (U(ex_stem, ex_dot), self.sb * 1.1, self.sb * 1.1)
        g["exclamdown"] = (rotate(g["exclam"][0], 180, origin=(sw * 0.5, X_H * 0.5)), self.sb * 1.1, self.sb * 1.1)

        # ? and ¿
        qw = W(435)
        q_curve = stroke_cubics([
            ((sw * 0.55, CAP_H - 155), (sw * 0.55, CAP_H - 25), (qw * 0.28, CAP_H + OV_CAP - hw * 0.5), (qw * 0.50, CAP_H + OV_CAP - hw * 0.5)),
            ((qw * 0.50, CAP_H + OV_CAP - hw * 0.5), (qw * 0.80, CAP_H + OV_CAP - hw * 0.5), (qw - sw * 0.50, CAP_H - 55), (qw - sw * 0.50, CAP_H - 165)),
            ((qw - sw * 0.50, CAP_H - 165), (qw - sw * 0.50, CAP_H - 280), (qw * 0.48, 355), (qw * 0.48, 265)),
            ((qw * 0.48, 265), (qw * 0.48, 235), (qw * 0.48, 220), (qw * 0.48, 200)),
        ], sw * 0.95, hw * 0.92, fillet_r=r * 0.8)
        q_dot = circle_fill(qw * 0.48, dot_r, dot_r)
        g["question"] = (U(q_curve, q_dot), self.sb * 0.8, self.sb * 0.8)
        g["questiondown"] = (rotate(g["question"][0], 180, origin=(qw * 0.48, X_H * 0.5)), self.sb * 0.8, self.sb * 0.8)

        # Quotes: ' " ` ‘ ’ “ ”
        sq_h = 215
        g["quotesingle"] = (stem_rect(0, CAP_H - sq_h, sw * 0.86, CAP_H, r * 0.75), self.sb * 0.9, self.sb * 0.9)
        g["quotedbl"] = (
            U(stem_rect(0, CAP_H - sq_h, sw * 0.82, CAP_H, r * 0.7),
              stem_rect(sw * 1.45, CAP_H - sq_h, sw * 2.27, CAP_H, r * 0.7)),
            self.sb * 0.85, self.sb * 0.85,
        )
        g["grave"] = (diag_bar(0, CAP_H + 35, 115, CAP_H - 85, sw * 0.82, r * 0.65, cut="perp"), self.sb, self.sb)

        # Typographic curly quotes
        qr = sw * 0.58
        q_right_1 = U(
            circle_fill(qr, CAP_H - qr, qr),
            stroke_cubics([((qr * 1.45, CAP_H - qr), (qr * 1.45, CAP_H - 145), (qr * 0.85, CAP_H - 205), (qr * 0.15, CAP_H - 225))], sw * 0.62, sw * 0.58, fillet_r=r * 0.4),
        )
        q_left_1 = rotate(q_right_1, 180, origin=(qr, CAP_H - 112))
        g["quoteright"] = (q_right_1, self.sb * 0.8, self.sb * 0.8)
        g["quoteleft"] = (q_left_1, self.sb * 0.8, self.sb * 0.8)
        q_gap = qr * 2.2 + 36
        g["quotedblright"] = (U(q_right_1, translate(q_right_1, xoff=q_gap)), self.sb * 0.8, self.sb * 0.8)
        g["quotedblleft"] = (U(q_left_1, translate(q_left_1, xoff=q_gap)), self.sb * 0.8, self.sb * 0.8)

        # Dashes & underscore: - – — _ −
        dash_y = X_H * 0.52
        g["hyphen"] = (stem_rect(0, dash_y - hw * 0.46, W(290), dash_y + hw * 0.46, r * 0.75), self.sb * 0.85, self.sb * 0.85)
        g["endash"] = (stem_rect(0, dash_y - hw * 0.46, W(460), dash_y + hw * 0.46, r * 0.75), self.sb * 0.85, self.sb * 0.85)
        g["emdash"] = (stem_rect(0, dash_y - hw * 0.46, W(780), dash_y + hw * 0.46, r * 0.75), self.sb * 0.75, self.sb * 0.75)
        g["underscore"] = (stem_rect(0, -140, W(520), -140 + hw * 0.88, r * 0.65), self.sb * 0.3, self.sb * 0.3)

        # Math: + − × ÷ = ± < > °
        mw = W(460)
        my = CAP_H * 0.43
        g["minus"] = (stem_rect(0, my - hw * 0.46, mw, my + hw * 0.46, r * 0.75), self.sb * 0.9, self.sb * 0.9)
        g["plus"] = (
            U(stem_rect(0, my - hw * 0.46, mw, my + hw * 0.46, r * 0.75),
              stem_rect(mw * 0.5 - hw * 0.46, my - mw * 0.5, mw * 0.5 + hw * 0.46, my + mw * 0.5, r * 0.75)),
            self.sb * 0.9, self.sb * 0.9,
        )
        g["multiply"] = (
            U(diag_bar(45, my - 185, mw - 45, my + 185, hw * 0.92, r * 0.7, cut="perp"),
              diag_bar(45, my + 185, mw - 45, my - 185, hw * 0.92, r * 0.7, cut="perp")),
            self.sb * 0.9, self.sb * 0.9,
        )
        g["divide"] = (
            U(stem_rect(0, my - hw * 0.46, mw, my + hw * 0.46, r * 0.75),
              circle_fill(mw * 0.5, my + 165, dot_r * 0.95),
              circle_fill(mw * 0.5, my - 165, dot_r * 0.95)),
            self.sb * 0.9, self.sb * 0.9,
        )
        eq_gap = 92
        g["equal"] = (
            U(stem_rect(0, my + eq_gap - hw * 0.45, mw, my + eq_gap + hw * 0.45, r * 0.7),
              stem_rect(0, my - eq_gap - hw * 0.45, mw, my - eq_gap + hw * 0.45, r * 0.7)),
            self.sb * 0.9, self.sb * 0.9,
        )
        g["plusminus"] = (
            U(stem_rect(0, my + 45 - hw * 0.44, mw, my + 45 + hw * 0.44, r * 0.7),
              stem_rect(mw * 0.5 - hw * 0.44, my + 45 - 190, mw * 0.5 + hw * 0.44, my + 45 + 190, r * 0.7),
              stem_rect(0, my - 235, mw, my - 235 + hw * 0.88, r * 0.7)),
            self.sb * 0.9, self.sb * 0.9,
        )
        lt = stroke_polyline([(mw * 0.88, my + 195), (mw * 0.12, my), (mw * 0.88, my - 195)], hw * 0.92, hw * 0.92, fillet_r=r * 0.7)
        g["less"] = (lt, self.sb * 0.9, self.sb * 0.9)
        g["greater"] = (rotate(lt, 180, origin=(mw * 0.5, my)), self.sb * 0.9, self.sb * 0.9)

        # Guillemets « »
        gl1 = stroke_polyline([(200, X_H * 0.78), (65, X_H * 0.50), (200, X_H * 0.22)], sw * 0.78, hw * 0.78, fillet_r=r * 0.5)
        g["guillemotleft"] = (U(gl1, translate(gl1, xoff=155)), self.sb * 0.85, self.sb * 0.85)
        g["guillemotright"] = (rotate(g["guillemotleft"][0], 180, origin=(210, X_H * 0.50)), self.sb * 0.85, self.sb * 0.85)

        # Degree °
        deg_r = 118
        g["degree"] = (circle_ring(deg_r, CAP_H - deg_r + 10, deg_r, sw * 0.68), self.sb * 0.8, self.sb * 0.8)

        # Brackets & Slashes: ( ) [ ] { } / \ |
        p_segs = [((215, CAP_H + 55), (50, CAP_H * 0.65), (50, CAP_H * 0.25), (215, -135))]
        g["parenleft"] = (stroke_cubics(p_segs, sw * 0.88, hw * 0.86, fillet_r=r * 0.7), self.sb * 0.75, self.sb * 0.55)
        g["parenright"] = (rotate(g["parenleft"][0], 180, origin=(130, (CAP_H + 55 - 135) * 0.5)), self.sb * 0.55, self.sb * 0.75)

        b_h_top, b_h_bot = CAP_H + 55, -135
        bl = U(
            stem_rect(0, b_h_bot, sw * 0.88, b_h_top, r * 0.7),
            stem_rect(0, b_h_top - hw * 0.86, 225, b_h_top, r * 0.7),
            stem_rect(0, b_h_bot, 225, b_h_bot + hw * 0.86, r * 0.7),
        )
        g["bracketleft"] = (bl, self.sb * 0.85, self.sb * 0.60)
        g["bracketright"] = (rotate(bl, 180, origin=(112, (b_h_top + b_h_bot) * 0.5)), self.sb * 0.60, self.sb * 0.85)

        br_mid = (b_h_top + b_h_bot) * 0.5
        br_l = stroke_cubics([
            ((245, b_h_top - hw * 0.4), (145, b_h_top - hw * 0.4), (125, b_h_top - 85), (125, br_mid + 95)),
            ((125, br_mid + 95), (125, br_mid + 20), (85, br_mid), (28, br_mid)),
        ], sw * 0.86, hw * 0.84, fillet_r=r * 0.6)
        br_l2 = stroke_cubics([
            ((28, br_mid), (85, br_mid), (125, br_mid - 20), (125, br_mid - 95)),
            ((125, br_mid - 95), (125, b_h_bot + 85), (145, b_h_bot + hw * 0.4), (245, b_h_bot + hw * 0.4)),
        ], sw * 0.86, hw * 0.84, fillet_r=r * 0.6)
        g["braceleft"] = (U(br_l, br_l2), self.sb * 0.75, self.sb * 0.60)
        g["braceright"] = (rotate(g["braceleft"][0], 180, origin=(136, br_mid)), self.sb * 0.60, self.sb * 0.75)

        g["slash"] = (diag_bar(340, CAP_H + 55, 25, -135, sw * 0.88, r * 0.75, cut="horiz"), self.sb * 0.45, self.sb * 0.45)
        g["backslash"] = (diag_bar(25, CAP_H + 55, 340, -135, sw * 0.88, r * 0.75, cut="horiz"), self.sb * 0.45, self.sb * 0.45)
        g["bar"] = (stem_rect(0, -140, sw * 0.86, CAP_H + 60, r * 0.7), self.sb * 1.3, self.sb * 1.3)

        # ^ ~ * # % & @
        g["asciicircum"] = (stroke_polyline([(25, 455), (215, CAP_H), (405, 455)], sw * 0.86, hw * 0.86, fillet_r=r * 0.65), self.sb * 0.75, self.sb * 0.75)
        g["asciitilde"] = (
            stroke_cubics([
                ((20, my - 25), (110, my + 120), (210, my + 85), (265, my)),
                ((265, my), (320, my - 85), (420, my - 120), (510, my + 25)),
            ], sw * 0.84, hw * 0.84, fillet_r=r * 0.65),
            self.sb * 0.75, self.sb * 0.75,
        )

        # Asterisk * (5-petal clean geometric star)
        acx, acy, ar = 185.0, CAP_H - 165.0, 165.0
        a_arms = []
        for k in range(5):
            ang = math.radians(90 + k * 72)
            a_arms.append(diag_bar(acx, acy, acx + ar * math.cos(ang), acy + ar * math.sin(ang), sw * 0.72, r * 0.55, cut="perp"))
        g["asterisk"] = (U(*a_arms), self.sb * 0.75, self.sb * 0.75)

        # Hash #
        hw_h = W(545)
        g["numbersign"] = (
            U(diag_bar(hw_h * 0.25, 15, hw_h * 0.37, CAP_H - 15, sw * 0.84, r * 0.7, cut="horiz"),
              diag_bar(hw_h * 0.63, 15, hw_h * 0.75, CAP_H - 15, sw * 0.84, r * 0.7, cut="horiz"),
              stem_rect(25, CAP_H * 0.65 - hw * 0.42, hw_h - 10, CAP_H * 0.65 + hw * 0.42, r * 0.7),
              stem_rect(10, CAP_H * 0.33 - hw * 0.42, hw_h - 25, CAP_H * 0.33 + hw * 0.42, r * 0.7)),
            self.sb * 0.75, self.sb * 0.75,
        )

        # Percent %
        pw_p = W(685)
        p_r = 128.0
        g["percent"] = (
            U(circle_ring(p_r, CAP_H - p_r, p_r, sw * 0.72),
              circle_ring(pw_p - p_r, p_r, p_r, sw * 0.72),
              diag_bar(pw_p * 0.76, CAP_H, pw_p * 0.24, 0, sw * 0.82, r * 0.7, cut="horiz")),
            self.sb * 0.75, self.sb * 0.75,
        )

        # Ampersand &
        amp_w = W(615)
        amp_segs = [
            ((amp_w - sw * 0.45, 25), (amp_w * 0.65, 240), (amp_w * 0.30, 440), (amp_w * 0.22, 540)),
            ((amp_w * 0.22, 540), (amp_w * 0.16, 650), (amp_w * 0.28, CAP_H + OV_CAP - hw * 0.48), (amp_w * 0.42, CAP_H + OV_CAP - hw * 0.48)),
            ((amp_w * 0.42, CAP_H + OV_CAP - hw * 0.48), (amp_w * 0.62, CAP_H + OV_CAP - hw * 0.48), (amp_w * 0.66, 560), (amp_w * 0.56, 480)),
            ((amp_w * 0.56, 480), (amp_w * 0.46, 395), (sw * 0.52, 330), (sw * 0.52, 195)),
            ((sw * 0.52, 195), (sw * 0.52, 55), (amp_w * 0.22, -OV_CAP + hw * 0.48), (amp_w * 0.42, -OV_CAP + hw * 0.48)),
            ((amp_w * 0.42, -OV_CAP + hw * 0.48), (amp_w * 0.64, -OV_CAP + hw * 0.48), (amp_w * 0.78, 125), (amp_w - sw * 0.42, 315)),
        ]
        g["ampersand"] = (stroke_cubics(amp_segs, sw * 0.90, hw * 0.88, fillet_r=r * 0.75), self.sb * 0.75, self.sb * 0.65)

        # At @
        at_w = W(740)
        at_cx, at_cy = at_w * 0.50, CAP_H * 0.44
        at_outer = stroke_cubics(
            arc_cubics(at_cx, at_cy, at_w * 0.46, CAP_H * 0.52, -55, 290),
            sw * 0.74, hw * 0.72, fillet_r=r * 0.6, n_per_seg=22
        )
        at_inner = superellipse_ring(at_cx - 18, at_cy + 10, 150, 175, sw * 0.76, hw * 0.72, 2.25, 2.15)
        at_tail = stroke_cubics([
            ((at_cx + 128, at_cy + 165), (at_cx + 105, at_cy - 65), (at_cx + 115, at_cy - 155), (at_cx + 210, at_cy - 145)),
            ((at_cx + 210, at_cy - 145), (at_cx + 310, at_cy - 135), (at_cx + at_w * 0.45, at_cy - 25), (at_cx + at_w * 0.45, at_cy + 45)),
        ], sw * 0.74, hw * 0.72, fillet_r=r * 0.5)
        g["at"] = (U(at_outer, at_inner, at_tail), self.sb * 0.75, self.sb * 0.75)

        # Currency: $ € £ ¥ ₩ ₹
        # Dollar $
        dol_S = self.build_uppercase()["S"][0]
        minx, _, maxx, _ = dol_S.bounds
        dcx = (minx + maxx) * 0.5
        g["dollar"] = (U(dol_S, stem_rect(dcx - sw * 0.36, -85, dcx + sw * 0.36, CAP_H + 85, r * 0.6)), self.sb * 0.8, self.sb * 0.8)

        # Euro €
        eu_w = W(615)
        eu_c = stroke_cubics(arc_cubics(eu_w * 0.56, CAP_H * 0.5, eu_w * 0.46 - sw * 0.45, CAP_H * 0.5 + OV_CAP - hw * 0.5, 42, 318), sw * 0.96, hw * 0.94, fillet_r=r * 0.75)
        g["Euro"] = (
            U(eu_c,
              stem_rect(0, CAP_H * 0.58 - hw * 0.42, eu_w * 0.72, CAP_H * 0.58 + hw * 0.42, r * 0.6),
              stem_rect(0, CAP_H * 0.38 - hw * 0.42, eu_w * 0.65, CAP_H * 0.38 + hw * 0.42, r * 0.6)),
            self.sb * 0.7, self.sb * 0.7,
        )

        # Sterling £
        st_w = W(545)
        st_curve = stroke_cubics([
            ((st_w * 0.86, CAP_H - 125), (st_w * 0.80, CAP_H + OV_CAP - hw * 0.48), (st_w * 0.56, CAP_H + OV_CAP - hw * 0.48), (st_w * 0.42, CAP_H + OV_CAP - hw * 0.48)),
            ((st_w * 0.42, CAP_H + OV_CAP - hw * 0.48), (st_w * 0.22, CAP_H + OV_CAP - hw * 0.48), (st_w * 0.22, CAP_H - 110), (st_w * 0.22, 235)),
            ((st_w * 0.22, 235), (st_w * 0.22, 105), (st_w * 0.16, 40), (sw * 0.52, hw * 0.5)),
        ], sw * 0.96, hw * 0.94, fillet_r=r * 0.75)
        g["sterling"] = (
            U(st_curve,
              stem_rect(12, 0, st_w - 15, hw, r),
              stem_rect(15, CAP_H * 0.46 - hw * 0.42, st_w * 0.72, CAP_H * 0.46 + hw * 0.42, r * 0.65)),
            self.sb * 0.75, self.sb * 0.75,
        )

        # Yen ¥
        yn_w = W(595)
        g["yen"] = (
            U(diag_bar(sw * 0.52, CAP_H, yn_w * 0.50, CAP_H * 0.44, sw * 0.94, r, cut="horiz"),
              diag_bar(yn_w - sw * 0.52, CAP_H, yn_w * 0.50, CAP_H * 0.44, sw * 0.94, r, cut="horiz"),
              stem_rect(yn_w * 0.50 - sw * 0.48, 0, yn_w * 0.50 + sw * 0.48, CAP_H * 0.48, r),
              stem_rect(yn_w * 0.12, CAP_H * 0.37 - hw * 0.40, yn_w * 0.88, CAP_H * 0.37 + hw * 0.40, r * 0.6),
              stem_rect(yn_w * 0.12, CAP_H * 0.19 - hw * 0.40, yn_w * 0.88, CAP_H * 0.19 + hw * 0.40, r * 0.6)),
            self.sb * 0.55, self.sb * 0.55,
        )

        # Won ₩
        wn_w = W(865)
        g["won"] = (
            U(diag_bar(sw * 0.52, CAP_H, wn_w * 0.26, 0, sw * 0.88, r, cut="horiz"),
              diag_bar(wn_w * 0.26, 0, wn_w * 0.50, CAP_H * 0.92, sw * 0.86, r, cut="horiz"),
              diag_bar(wn_w * 0.50, CAP_H * 0.92, wn_w * 0.74, 0, sw * 0.86, r, cut="horiz"),
              diag_bar(wn_w * 0.74, 0, wn_w - sw * 0.52, CAP_H, sw * 0.88, r, cut="horiz"),
              stem_rect(0, CAP_H * 0.52 - hw * 0.38, wn_w, CAP_H * 0.52 + hw * 0.38, r * 0.6),
              stem_rect(0, CAP_H * 0.31 - hw * 0.38, wn_w, CAP_H * 0.31 + hw * 0.38, r * 0.6)),
            self.sb * 0.50, self.sb * 0.50,
        )

        # Indian Rupee ₹
        rp_w = W(545)
        rp_curve = stroke_cubics([
            ((rp_w * 0.18, CAP_H - hw * 0.5), (rp_w * 0.55, CAP_H - hw * 0.5), (rp_w * 0.76, CAP_H - 95), (rp_w * 0.76, CAP_H * 0.56)),
            ((rp_w * 0.76, CAP_H * 0.56), (rp_w * 0.76, CAP_H * 0.35), (rp_w * 0.52, CAP_H * 0.31), (rp_w * 0.12, CAP_H * 0.31)),
        ], sw * 0.94, hw * 0.92, fillet_r=r * 0.6)
        rp_leg = diag_bar(rp_w * 0.16, CAP_H * 0.34, rp_w * 0.72, 0, sw * 0.94, r, cut="horiz")
        g["rupeeindian"] = (
            U(stem_rect(0, CAP_H - hw * 0.92, rp_w, CAP_H, r * 0.7),
              stem_rect(0, CAP_H * 0.66 - hw * 0.42, rp_w, CAP_H * 0.66 + hw * 0.42, r * 0.65),
              rp_curve, rp_leg),
            self.sb * 0.75, self.sb * 0.75,
        )

        # Arrows: ← → ↑ ↓
        ar_w = W(640)
        ar_y = CAP_H * 0.45
        ar_shaft = stem_rect(65, ar_y - hw * 0.42, ar_w - 15, ar_y + hw * 0.42, r * 0.65)
        ar_head = stroke_polyline([(245, ar_y + 185), (52, ar_y), (245, ar_y - 185)], sw * 0.84, hw * 0.84, fillet_r=r * 0.65)
        g["arrowleft"] = (U(ar_shaft, ar_head), self.sb * 0.85, self.sb * 0.85)
        g["arrowright"] = (rotate(g["arrowleft"][0], 180, origin=(ar_w * 0.5, ar_y)), self.sb * 0.85, self.sb * 0.85)
        g["arrowup"] = (rotate(g["arrowleft"][0], -90, origin=(ar_w * 0.5, ar_y)), self.sb * 0.85, self.sb * 0.85)
        g["arrowdown"] = (rotate(g["arrowleft"][0], 90, origin=(ar_w * 0.5, ar_y)), self.sb * 0.85, self.sb * 0.85)

        # Checkmark ✓ & Multiplication X ✕
        g["checkmark"] = (
            stroke_polyline([(35, 315), (225, 95), (615, CAP_H - 35)], sw * 0.92, hw * 0.92, fillet_r=r * 0.75),
            self.sb * 0.75, self.sb * 0.75,
        )
        g["uni2715"] = (
            U(diag_bar(35, 95, 535, CAP_H - 95, sw * 0.92, r * 0.75, cut="perp"),
              diag_bar(35, CAP_H - 95, 535, 95, sw * 0.92, r * 0.75, cut="perp")),
            self.sb * 0.85, self.sb * 0.85,
        )

        # © ® ™
        cr_r = 355.0
        cr_ring = circle_ring(cr_r, CAP_H * 0.48, cr_r, sw * 0.62)
        cr_c = stroke_cubics(arc_cubics(cr_r + 12, CAP_H * 0.48, 170, 185, 45, 315), sw * 0.70, hw * 0.68, fillet_r=r * 0.5)
        g["copyright"] = (U(cr_ring, cr_c), self.sb * 0.75, self.sb * 0.75)

        reg_r = 250.0
        reg_cy = CAP_H - reg_r + 10
        reg_ring = circle_ring(reg_r, reg_cy, reg_r, sw * 0.52)
        # Mini R inside ®
        reg_R = scale(self.build_uppercase()["R"][0], xfact=0.38, yfact=0.38, origin=(0, 0))
        rminx, rminy, rmaxx, rmaxy = reg_R.bounds
        reg_R = translate(reg_R, xoff=reg_r - (rminx + rmaxx) * 0.5, yoff=reg_cy - (rminy + rmaxy) * 0.5)
        g["registered"] = (U(reg_ring, reg_R), self.sb * 0.75, self.sb * 0.75)

        # TM ™
        tm_T = scale(self.build_uppercase()["T"][0], xfact=0.44, yfact=0.44, origin=(0, 0))
        tm_M = scale(self.build_uppercase()["M"][0], xfact=0.44, yfact=0.44, origin=(0, 0))
        tminx, tminy, tmaxx, tmaxy = tm_T.bounds
        mminx, mminy, mmax, mmaxy = tm_M.bounds
        tm_T = translate(tm_T, xoff=-tminx, yoff=CAP_H - tmaxy)
        tm_M = translate(tm_M, xoff=(tmaxx - tminx) + 32 - mminx, yoff=CAP_H - mmaxy)
        g["trademark"] = (U(tm_T, tm_M), self.sb * 0.65, self.sb * 0.65)

        # Music Notes: ♪ (U+266A) and ♫ (U+266B) — YonSound signature UI symbols!
        n_head = rotate(superellipse_fill(140, 110, 125, 92, exp=2.1), 22, origin=(140, 110))
        n_stem = stem_rect(225, 110, 225 + sw * 0.78, CAP_H, r * 0.6)
        n_flag = stroke_cubics([
            ((225 + sw * 0.39, CAP_H - 35), (370, CAP_H - 95), (455, CAP_H - 210), (415, CAP_H - 355)),
        ], sw * 0.76, hw * 0.74, fillet_r=r * 0.55)
        g["eighthnote"] = (U(n_head, n_stem, n_flag), self.sb * 0.85, self.sb * 0.85)

        bn_dx = 345
        bn_h1 = rotate(superellipse_fill(135, 100, 118, 86, exp=2.1), 22, origin=(135, 100))
        bn_h2 = rotate(superellipse_fill(135 + bn_dx, 145, 118, 86, exp=2.1), 22, origin=(135 + bn_dx, 145))
        bn_s1 = stem_rect(215, 100, 215 + sw * 0.74, CAP_H - 55, r * 0.55)
        bn_s2 = stem_rect(215 + bn_dx, 145, 215 + bn_dx + sw * 0.74, CAP_H, r * 0.55)
        bn_beam = filleted_poly([
            (215, CAP_H - 55 - hw * 1.15), (215 + bn_dx + sw * 0.74, CAP_H - hw * 1.15),
            (215 + bn_dx + sw * 0.74, CAP_H), (215, CAP_H - 55),
        ], r * 0.55)
        g["beamedeighthnotes"] = (U(bn_h1, bn_h2, bn_s1, bn_s2, bn_beam), self.sb * 0.8, self.sb * 0.8)

        # Section § & Pilcrow ¶
        sec_w = W(485)
        sec_s1 = stroke_cubics([
            ((sec_w * 0.82, CAP_H - 75), (sec_w * 0.72, CAP_H + 10), (sec_w * 0.30, CAP_H + 10), (sec_w * 0.22, CAP_H - 95)),
            ((sec_w * 0.22, CAP_H - 95), (sec_w * 0.16, CAP_H - 195), (sec_w * 0.84, 345), (sec_w * 0.84, 215)),
            ((sec_w * 0.84, 215), (sec_w * 0.84, 95), (sec_w * 0.65, 20), (sec_w * 0.45, 20)),
        ], sw * 0.80, hw * 0.78, fillet_r=r * 0.6)
        sec_s2 = rotate(sec_s1, 180, origin=(sec_w * 0.5, CAP_H * 0.44))
        g["section"] = (U(sec_s1, sec_s2), self.sb * 0.85, self.sb * 0.85)

        pil_w = W(510)
        pil_s1 = stem_rect(pil_w * 0.50, -65, pil_w * 0.50 + sw * 0.84, CAP_H, r * 0.65)
        pil_s2 = stem_rect(pil_w - sw * 0.84, -65, pil_w, CAP_H, r * 0.65)
        pil_top = stem_rect(pil_w * 0.30, CAP_H - hw * 0.85, pil_w, CAP_H, r * 0.65)
        pil_bowl = superellipse_fill(pil_w * 0.30, CAP_H - 175, pil_w * 0.30, 175, exp=2.2)
        pil_bowl = D(pil_bowl, stem_rect(pil_w * 0.50, 0, pil_w + 100, CAP_H + 100, 0))
        g["paragraph"] = (U(pil_s1, pil_s2, pil_top, pil_bowl), self.sb * 0.85, self.sb * 0.85)

        return g

    # -------------------------------------------------------------------------
    # DIACRITIC ACCENTS & EXTENDED LATIN (Latin-1 + Latin Extended-A)
    # -------------------------------------------------------------------------
    def make_accent(self, kind: str, is_upper: bool) -> Polygon:
        sw, hw, r = self.sw, self.hw, self.r
        y0 = 785.0 if is_upper else 598.0
        if kind == "acute":
            return diag_bar(0, y0, 110, y0 + 125, sw * 0.80, r * 0.55, cut="perp")
        elif kind == "grave":
            return diag_bar(110, y0, 0, y0 + 125, sw * 0.80, r * 0.55, cut="perp")
        elif kind == "circumflex":
            return stroke_polyline([(0, y0 + 10), (115, y0 + 120), (230, y0 + 10)], sw * 0.78, hw * 0.78, fillet_r=r * 0.5)
        elif kind == "caron":
            return stroke_polyline([(0, y0 + 120), (115, y0 + 10), (230, y0 + 120)], sw * 0.78, hw * 0.78, fillet_r=r * 0.5)
        elif kind == "breve":
            return stroke_cubics([
                ((0, y0 + 110), (25, y0 + 10), (195, y0 + 10), (220, y0 + 110)),
            ], sw * 0.76, hw * 0.74, fillet_r=r * 0.5)
        elif kind == "tilde":
            return stroke_cubics([
                ((0, y0 + 35), (65, y0 + 120), (115, y0 + 95), (150, y0 + 60)),
                ((150, y0 + 60), (185, y0 + 25), (235, y0 + 0), (295, y0 + 85)),
            ], sw * 0.74, hw * 0.72, fillet_r=r * 0.5)
        elif kind == "dieresis":
            dr = sw * 0.56
            sp = dr * 2.1 + 78
            return U(circle_fill(dr, y0 + dr, dr), circle_fill(dr + sp, y0 + dr, dr))
        elif kind == "ring":
            rr = 76.0
            return circle_ring(rr, y0 + rr - 8, rr, sw * 0.52)
        elif kind == "macron":
            return stem_rect(0, y0 + 28, 255, y0 + 28 + hw * 0.82, r * 0.55)
        elif kind == "dotaccent":
            dr = sw * 0.58
            return circle_fill(dr, y0 + dr, dr)
        elif kind == "cedilla":
            return stroke_cubics([
                ((55, 10), (55, -55), (115, -60), (115, -110)),
                ((115, -110), (115, -155), (65, -172), (10, -162)),
            ], sw * 0.64, hw * 0.62, fillet_r=r * 0.45)
        elif kind == "ogonek":
            return stroke_cubics([
                ((65, 15), (15, -65), (25, -145), (115, -155)),
            ], sw * 0.64, hw * 0.62, fillet_r=r * 0.45)
        return Polygon()

    def attach_accent(self, base_geom: Polygon, kind: str, is_upper: bool, x_bias: float = 0.5) -> Polygon:
        bminx, _, bmaxx, _ = base_geom.bounds
        acc = self.make_accent(kind, is_upper)
        aminx, _, amaxx, _ = acc.bounds
        target_cx = bminx + (bmaxx - bminx) * x_bias
        acc_cx = (aminx + amaxx) * 0.5
        acc_t = translate(acc, xoff=target_cx - acc_cx)
        return U(base_geom, acc_t)

    def build_extended_latin(self, lower: dict, upper: dict) -> Dict[str, Tuple[Polygon, float, float]]:
        sw, hw, r = self.sw, self.hw, self.r
        W = self.W
        g = {}

        # 1. Special standalone & ligature letters
        # ß (germandbls)
        sz_w = W(545)
        sz_stem = stem_rect(0, 0, sw * 0.96, ASC_H - 125, r)
        sz_curve = stroke_cubics([
            ((sw * 0.48, ASC_H - 135), (sw * 0.48, ASC_H - hw * 0.45), (sz_w * 0.35, ASC_H - hw * 0.45), (sz_w * 0.52, ASC_H - hw * 0.45)),
            ((sz_w * 0.52, ASC_H - hw * 0.45), (sz_w * 0.82, ASC_H - hw * 0.45), (sz_w * 0.86, ASC_H - 155), (sz_w * 0.66, X_H * 0.82)),
            ((sz_w * 0.66, X_H * 0.82), (sz_w * 0.94, X_H * 0.66), (sz_w - sw * 0.50, 295), (sz_w - sw * 0.50, 175)),
            ((sz_w - sw * 0.50, 175), (sz_w - sw * 0.50, 45), (sz_w * 0.76, -OV + hw * 0.48), (sz_w * 0.48, -OV + hw * 0.48)),
            ((sz_w * 0.48, -OV + hw * 0.48), (sz_w * 0.34, -OV + hw * 0.48), (sz_w * 0.25, -OV + hw * 0.60), (sw * 1.45, hw * 0.55)),
        ], sw * 0.94, hw * 0.90, fillet_r=r * 0.75)
        g["germandbls"] = (U(sz_stem, sz_curve), self.sb, self.sb * 0.8)

        # Æ / æ
        A_geom = upper["A"][0]
        E_geom = upper["E"][0]
        _, _, amaxx, _ = A_geom.bounds
        ae_E = translate(E_geom, xoff=amaxx - sw * 1.85)
        # Trim A right leg slightly to join E cleanly
        A_mod = U(
            diag_bar(sw * 0.52, 0, W(455), CAP_H, sw * 0.96, r, cut="horiz"),
            stem_rect(W(115), CAP_H * 0.29, W(455) + sw * 0.5, CAP_H * 0.29 + hw * 0.94, r * 0.5),
            translate(E_geom, xoff=W(455) - sw * 0.45),
        )
        g["AE"] = (A_mod, self.sb * 0.45, self.sb * 0.85)

        a_g = lower["a"][0]
        e_g = lower["e"][0]
        _, _, amx, _ = a_g.bounds
        g["ae"] = (U(a_g, translate(e_g, xoff=amx - sw * 0.96)), self.sb * 0.8, self.sb * 0.75)

        # Œ / œ
        O_g = upper["O"][0]
        _, _, omx, _ = O_g.bounds
        oe_clip = D(O_g, stem_rect(omx * 0.72, -50, omx + 50, CAP_H + 50, 0))
        g["OE"] = (U(oe_clip, translate(E_geom, xoff=omx * 0.65)), self.sb * 0.78, self.sb * 0.85)

        o_g = lower["o"][0]
        _, _, omxl, _ = o_g.bounds
        g["oe"] = (U(o_g, translate(e_g, xoff=omxl - sw * 1.05)), self.sb * 0.78, self.sb * 0.75)

        # Ø / ø
        O_sl = diag_bar(omx * 0.84, CAP_H + 50, omx * 0.16, -50, sw * 0.82, r * 0.65, cut="perp")
        g["Oslash"] = (U(O_g, O_sl), self.sb * 0.78, self.sb * 0.78)
        o_sl = diag_bar(omxl * 0.84, X_H + 45, omxl * 0.16, -45, sw * 0.78, r * 0.6, cut="perp")
        g["oslash"] = (U(o_g, o_sl), self.sb * 0.78, self.sb * 0.78)

        # Ð / Đ (Eth & Dcroat)
        D_g = upper["D"][0]
        d_bar = stem_rect(-W(95), CAP_H * 0.50 - hw * 0.44, W(290), CAP_H * 0.50 + hw * 0.44, r * 0.6)
        g["Eth"] = (U(D_g, d_bar), self.sb * 0.65, self.sb * 0.82)
        g["Dcroat"] = (U(D_g, d_bar), self.sb * 0.65, self.sb * 0.82)

        # đ (dcroat)
        d_g = lower["d"][0]
        _, _, dmx, _ = d_g.bounds
        g["dcroat"] = (U(d_g, stem_rect(dmx - sw * 1.95, X_H + 75, dmx + sw * 0.95, X_H + 75 + hw * 0.84, r * 0.55)), self.sb * 0.78, self.sb * 0.65)

        # ð (eth)
        eth_bowl = superellipse_ring(W(260), X_H * 0.48, W(260), X_H * 0.48 + OV, sw * 0.96, hw * 0.94, 2.30, 2.20)
        eth_top = stroke_cubics([
            ((W(505) - sw * 0.45, X_H * 0.52), (W(495), ASC_H - 95), (W(365), ASC_H - 25), (W(145), ASC_H - 35)),
        ], sw * 0.92, hw * 0.90, fillet_r=r * 0.7)
        eth_bar = diag_bar(W(205), X_H + 70, W(495), ASC_H - 10, sw * 0.72, r * 0.5, cut="perp")
        g["eth"] = (U(eth_bowl, eth_top, eth_bar), self.sb * 0.78, self.sb * 0.78)

        # Þ / þ (Thorn)
        th_w = W(575)
        th_stem = stem_rect(0, 0, sw * 1.04, CAP_H, r)
        th_bowl = stroke_cubics([
            ((sw * 0.5, CAP_H * 0.80), (th_w * 0.66, CAP_H * 0.80), (th_w - sw * 0.5, CAP_H * 0.80), (th_w - sw * 0.5, CAP_H * 0.50)),
            ((th_w - sw * 0.5, CAP_H * 0.50), (th_w - sw * 0.5, CAP_H * 0.20), (th_w * 0.66, CAP_H * 0.20), (sw * 0.5, CAP_H * 0.20)),
        ], sw * 1.02, hw * 0.98)
        g["Thorn"] = (U(th_stem, th_bowl), self.sb, self.sb * 0.78)
        g["thorn"] = (U(lower["p"][0], slanted_stem(0, 0, sw, ASC_H, r, top_slant=16.0)), self.sb, self.sb * 0.78)

        # Ł / ł (Lslash)
        L_g = upper["L"][0]
        g["Lslash"] = (U(L_g, diag_bar(-W(75), CAP_H * 0.34, W(285), CAP_H * 0.56, sw * 0.82, r * 0.6, cut="perp")), self.sb * 0.65, self.sb * 0.55)
        l_g = lower["l"][0]
        g["lslash"] = (U(l_g, diag_bar(-W(95), X_H * 0.45, sw + W(115), X_H * 0.78, sw * 0.78, r * 0.55, cut="perp")), self.sb * 0.60, self.sb * 0.60)

        # İ (Idotaccent)
        g["Idotaccent"] = (self.attach_accent(upper["I"][0], "dotaccent", True), self.sb * 1.1, self.sb * 1.1)

        # 2. Composed accented glyphs (Latin-1 + Latin Extended-A)
        def add_comp(gname, base_dict, base_key, accent_kind, is_upper, x_bias=0.5):
            bgeom, lsb, rsb = base_dict[base_key]
            g[gname] = (self.attach_accent(bgeom, accent_kind, is_upper, x_bias), lsb, rsb)

        # Uppercase Latin-1
        for gname, base, acc in [
            ("Agrave", "A", "grave"), ("Aacute", "A", "acute"), ("Acircumflex", "A", "circumflex"),
            ("Atilde", "A", "tilde"), ("Adieresis", "A", "dieresis"), ("Aring", "A", "ring"),
            ("Ccedilla", "C", "cedilla"),
            ("Egrave", "E", "grave"), ("Eacute", "E", "acute"), ("Ecircumflex", "E", "circumflex"), ("Edieresis", "E", "dieresis"),
            ("Igrave", "I", "grave"), ("Iacute", "I", "acute"), ("Icircumflex", "I", "circumflex"), ("Idieresis", "I", "dieresis"),
            ("Ntilde", "N", "tilde"),
            ("Ograve", "O", "grave"), ("Oacute", "O", "acute"), ("Ocircumflex", "O", "circumflex"),
            ("Otilde", "O", "tilde"), ("Odieresis", "O", "dieresis"),
            ("Ugrave", "U", "grave"), ("Uacute", "U", "acute"), ("Ucircumflex", "U", "circumflex"), ("Udieresis", "U", "dieresis"),
            ("Yacute", "Y", "acute"),
            # Latin Extended-A uppercase
            ("Amacron", "A", "macron"), ("Abreve", "A", "breve"), ("Aogonek", "A", "ogonek"),
            ("Cacute", "C", "acute"), ("Ccaron", "C", "caron"),
            ("Emacron", "E", "macron"), ("Eogonek", "E", "ogonek"),
            ("Gbreve", "G", "breve"),
            ("Nacute", "N", "acute"),
            ("Omacron", "O", "macron"),
            ("Rcaron", "R", "caron"),
            ("Sacute", "S", "acute"), ("Scedilla", "S", "cedilla"), ("Scaron", "S", "caron"),
            ("Umacron", "U", "macron"),
            ("Zacute", "Z", "acute"), ("Zdotaccent", "Z", "dotaccent"), ("Zcaron", "Z", "caron"),
        ]:
            xb = 0.85 if acc == "ogonek" else 0.50
            add_comp(gname, upper, base, acc, True, x_bias=xb)

        # Lowercase Latin-1 & Latin Extended-A
        for gname, base, acc in [
            ("agrave", "a", "grave"), ("aacute", "a", "acute"), ("acircumflex", "a", "circumflex"),
            ("atilde", "a", "tilde"), ("adieresis", "a", "dieresis"), ("aring", "a", "ring"),
            ("ccedilla", "c", "cedilla"),
            ("egrave", "e", "grave"), ("eacute", "e", "acute"), ("ecircumflex", "e", "circumflex"), ("edieresis", "e", "dieresis"),
            ("igrave", "dotlessi", "grave"), ("iacute", "dotlessi", "acute"), ("icircumflex", "dotlessi", "circumflex"), ("idieresis", "dotlessi", "dieresis"),
            ("ntilde", "n", "tilde"),
            ("ograve", "o", "grave"), ("oacute", "o", "acute"), ("ocircumflex", "o", "circumflex"),
            ("otilde", "o", "tilde"), ("odieresis", "o", "dieresis"),
            ("ugrave", "u", "grave"), ("uacute", "u", "acute"), ("ucircumflex", "u", "circumflex"), ("udieresis", "u", "dieresis"),
            ("yacute", "y", "acute"), ("ydieresis", "y", "dieresis"),
            # Latin Extended-A lowercase
            ("amacron", "a", "macron"), ("abreve", "a", "breve"), ("aogonek", "a", "ogonek"),
            ("cacute", "c", "acute"), ("ccaron", "c", "caron"),
            ("emacron", "e", "macron"), ("eogonek", "e", "ogonek"),
            ("gbreve", "g", "breve"),
            ("nacute", "n", "acute"),
            ("omacron", "o", "macron"),
            ("rcaron", "r", "caron"),
            ("sacute", "s", "acute"), ("scedilla", "s", "cedilla"), ("scaron", "s", "caron"),
            ("umacron", "u", "macron"),
            ("zacute", "z", "acute"), ("zdotaccent", "z", "dotaccent"), ("zcaron", "z", "caron"),
        ]:
            xb = 0.85 if acc == "ogonek" else (0.55 if base == "r" else 0.50)
            add_comp(gname, lower, base, acc, False, x_bias=xb)

        return g


# =============================================================================
# 4. UNICODE CMAP MAPPING
# =============================================================================

UNICODE_MAP: Dict[int, str] = {
    0x0020: "space",
    0x00A0: "nbspace",
    # Digits
    **{0x0030 + i: name for i, name in enumerate(["zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"])},
    # Uppercase A-Z
    **{0x0041 + i: chr(0x0041 + i) for i in range(26)},
    # Lowercase a-z
    **{0x0061 + i: chr(0x0061 + i) for i in range(26)},
    # ASCII Punctuation & Symbols
    0x0021: "exclam", 0x0022: "quotedbl", 0x0023: "numbersign", 0x0024: "dollar",
    0x0025: "percent", 0x0026: "ampersand", 0x0027: "quotesingle", 0x0028: "parenleft",
    0x0029: "parenright", 0x002A: "asterisk", 0x002B: "plus", 0x002C: "comma",
    0x002D: "hyphen", 0x002E: "period", 0x002F: "slash", 0x003A: "colon",
    0x003B: "semicolon", 0x003C: "less", 0x003D: "equal", 0x003E: "greater",
    0x003F: "question", 0x0040: "at", 0x005B: "bracketleft", 0x005C: "backslash",
    0x005D: "bracketright", 0x005E: "asciicircum", 0x005F: "underscore", 0x0060: "grave",
    0x007B: "braceleft", 0x007C: "bar", 0x007D: "braceright", 0x007E: "asciitilde",
    # YonSound UI, Currency & Punctuation Symbols
    0x00A1: "exclamdown", 0x00A3: "sterling", 0x00A5: "yen", 0x00A7: "section",
    0x00A9: "copyright", 0x00AB: "guillemotleft", 0x00AE: "registered", 0x00B0: "degree",
    0x00B1: "plusminus", 0x00B6: "paragraph", 0x00B7: "periodcentered", 0x00BB: "guillemotright",
    0x00BF: "questiondown", 0x00D7: "multiply", 0x00F7: "divide",
    0x2013: "endash", 0x2014: "emdash", 0x2018: "quoteleft", 0x2019: "quoteright",
    0x201C: "quotedblleft", 0x201D: "quotedblright", 0x2022: "bullet", 0x2026: "ellipsis",
    0x20A9: "won", 0x20AC: "Euro", 0x20B9: "rupeeindian", 0x2122: "trademark",
    0x2190: "arrowleft", 0x2191: "arrowup", 0x2192: "arrowright", 0x2193: "arrowdown",
    0x2212: "minus", 0x266A: "eighthnote", 0x266B: "beamedeighthnotes",
    0x2713: "checkmark", 0x2715: "uni2715",
    # Latin-1 Supplement Letters
    0x00C0: "Agrave", 0x00C1: "Aacute", 0x00C2: "Acircumflex", 0x00C3: "Atilde",
    0x00C4: "Adieresis", 0x00C5: "Aring", 0x00C6: "AE", 0x00C7: "Ccedilla",
    0x00C8: "Egrave", 0x00C9: "Eacute", 0x00CA: "Ecircumflex", 0x00CB: "Edieresis",
    0x00CC: "Igrave", 0x00CD: "Iacute", 0x00CE: "Icircumflex", 0x00CF: "Idieresis",
    0x00D0: "Eth", 0x00D1: "Ntilde", 0x00D2: "Ograve", 0x00D3: "Oacute",
    0x00D4: "Ocircumflex", 0x00D5: "Otilde", 0x00D6: "Odieresis", 0x00D8: "Oslash",
    0x00D9: "Ugrave", 0x00DA: "Uacute", 0x00DB: "Ucircumflex", 0x00DC: "Udieresis",
    0x00DD: "Yacute", 0x00DE: "Thorn", 0x00DF: "germandbls",
    0x00E0: "agrave", 0x00E1: "aacute", 0x00E2: "acircumflex", 0x00E3: "atilde",
    0x00E4: "adieresis", 0x00E5: "aring", 0x00E6: "ae", 0x00E7: "ccedilla",
    0x00E8: "egrave", 0x00E9: "eacute", 0x00EA: "ecircumflex", 0x00EB: "edieresis",
    0x00EC: "igrave", 0x00ED: "iacute", 0x00EE: "icircumflex", 0x00EF: "idieresis",
    0x00F0: "eth", 0x00F1: "ntilde", 0x00F2: "ograve", 0x00F3: "oacute",
    0x00F4: "ocircumflex", 0x00F5: "otilde", 0x00F6: "odieresis", 0x00F8: "oslash",
    0x00F9: "ugrave", 0x00FA: "uacute", 0x00FB: "ucircumflex", 0x00FC: "udieresis",
    0x00FD: "yacute", 0x00FE: "thorn", 0x00FF: "ydieresis",
    # Latin Extended-A
    0x0100: "Amacron", 0x0101: "amacron", 0x0102: "Abreve", 0x0103: "abreve",
    0x0104: "Aogonek", 0x0105: "aogonek", 0x0106: "Cacute", 0x0107: "cacute",
    0x010C: "Ccaron", 0x010D: "ccaron", 0x0110: "Dcroat", 0x0111: "dcroat",
    0x0112: "Emacron", 0x0113: "emacron", 0x0118: "Eogonek", 0x0119: "eogonek",
    0x011E: "Gbreve", 0x011F: "gbreve", 0x0130: "Idotaccent", 0x0131: "dotlessi",
    0x0141: "Lslash", 0x0142: "lslash", 0x0143: "Nacute", 0x0144: "nacute",
    0x014C: "Omacron", 0x014D: "omacron", 0x0152: "OE", 0x0153: "oe",
    0x0158: "Rcaron", 0x0159: "rcaron", 0x015A: "Sacute", 0x015B: "sacute",
    0x015E: "Scedilla", 0x015F: "scedilla", 0x0160: "Scaron", 0x0161: "scaron",
    0x016A: "Umacron", 0x016B: "umacron", 0x0179: "Zacute", 0x017A: "zacute",
    0x017B: "Zdotaccent", 0x017C: "zdotaccent", 0x017D: "Zcaron", 0x017E: "zcaron",
}


# =============================================================================
# 5. GPOS KERNING TABLE (OpenType FEA)
# =============================================================================

BASE_KERN_PAIRS: List[Tuple[str, str, int]] = [
    # Core uppercase diagonal/open pairs
    ("A", "V", -55), ("A", "W", -45), ("A", "Y", -60), ("A", "T", -52), ("A", "O", -18),
    ("A", "C", -18), ("A", "G", -18), ("A", "Q", -18), ("A", "v", -28), ("A", "w", -24), ("A", "y", -28),
    ("F", "A", -52), ("F", "a", -28), ("F", "e", -26), ("F", "o", -26), ("F", "period", -65), ("F", "comma", -65),
    ("K", "O", -22), ("K", "o", -18), ("K", "e", -18), ("K", "u", -14), ("K", "y", -16),
    ("L", "T", -56), ("L", "V", -52), ("L", "W", -42), ("L", "Y", -58), ("L", "O", -18), ("L", "y", -24),
    ("P", "A", -52), ("P", "a", -20), ("P", "e", -20), ("P", "o", -20), ("P", "period", -70), ("P", "comma", -70),
    ("R", "V", -18), ("R", "W", -16), ("R", "Y", -22), ("R", "T", -18), ("R", "O", -12),
    ("T", "A", -52), ("T", "O", -20), ("T", "C", -18), ("T", "a", -42), ("T", "e", -42),
    ("T", "o", -44), ("T", "r", -36), ("T", "u", -34), ("T", "y", -32), ("T", "c", -40),
    ("T", "s", -34), ("T", "period", -65), ("T", "comma", -65), ("T", "hyphen", -42),
    ("V", "A", -55), ("V", "O", -18), ("V", "a", -42), ("V", "e", -42), ("V", "o", -44),
    ("V", "u", -30), ("V", "r", -30), ("V", "period", -68), ("V", "comma", -68),
    ("W", "A", -45), ("W", "O", -16), ("W", "a", -34), ("W", "e", -34), ("W", "o", -36),
    ("W", "u", -24), ("W", "r", -24), ("W", "period", -55), ("W", "comma", -55),
    ("Y", "A", -60), ("Y", "O", -22), ("Y", "a", -48), ("Y", "e", -48), ("Y", "o", -52),
    ("Y", "u", -38), ("Y", "r", -36), ("Y", "i", -14), ("Y", "period", -72), ("Y", "comma", -72),
    # YonSound wordmark & core lowercase pairs
    ("y", "o", -18), ("o", "n", -8), ("n", "s", -6), ("s", "o", -8), ("o", "u", -8), ("u", "n", -6), ("n", "d", -8),
    ("f", "i", -8), ("f", "l", -8), ("f", "a", -16), ("f", "e", -14), ("f", "o", -14), ("f", "period", -35), ("f", "comma", -35),
    ("r", "n", -8), ("r", "a", -18), ("r", "e", -16), ("r", "o", -16), ("r", "c", -16), ("r", "d", -16),
    ("r", "y", 6), ("r", "period", -48), ("r", "comma", -48),
    ("t", "y", -10), ("t", "o", -10), ("t", "e", -8), ("t", "a", -8),
    ("v", "a", -20), ("v", "e", -18), ("v", "o", -20), ("v", "period", -48), ("v", "comma", -48),
    ("w", "a", -18), ("w", "e", -16), ("w", "o", -18), ("w", "period", -42), ("w", "comma", -42),
    ("y", "a", -20), ("y", "e", -18), ("y", "period", -48), ("y", "comma", -48),
    ("k", "o", -16), ("k", "e", -16), ("k", "a", -14),
    ("a", "v", -16), ("a", "w", -14), ("a", "y", -18), ("e", "v", -14), ("e", "w", -12), ("e", "y", -14),
    ("o", "v", -16), ("o", "w", -14), ("o", "y", -16), ("o", "x", -14),
    ("c", "o", -10), ("c", "a", -8), ("c", "e", -8),
    # Common accented international artist kerning
    ("Y", "oacute", -52), ("Y", "odieresis", -52), ("T", "eacute", -42), ("T", "oacute", -44),
    ("V", "aacute", -42), ("W", "aacute", -34), ("r", "oacute", -16), ("r", "eacute", -16),
]


def build_kern_fea(valid_glyphs: set, kern_scale: float) -> str:
    lines = ["languagesystem DFLT dflt;", "languagesystem latn dflt;", "feature kern {"]
    seen = set()
    for a, b, val in BASE_KERN_PAIRS:
        if a in valid_glyphs and b in valid_glyphs and (a, b) not in seen:
            seen.add((a, b))
            k = int(round(val * kern_scale))
            if k != 0:
                lines.append(f"    pos {a} {b} {k};")
    lines.append("} kern;")
    return "\n".join(lines)


# =============================================================================
# 6. CFF CONTOUR EMITTER (Strict CCW Outer / CW Inner Winding Order)
# =============================================================================

def _ring_signed_area(pts) -> float:
    area = 0.0
    n = len(pts)
    for i in range(n):
        x0, y0 = pts[i]
        x1, y1 = pts[(i + 1) % n]
        area += x0 * y1 - x1 * y0
    return area * 0.5


def _prepare_ring(coords, want_ccw: bool) -> List[Tuple[int, int]]:
    pts = list(coords)
    if len(pts) > 1 and pts[0] == pts[-1]:
        pts = pts[:-1]
    if len(pts) < 3:
        return []
    area = _ring_signed_area(pts)
    if (want_ccw and area < 0) or (not want_ccw and area > 0):
        pts.reverse()
    rounded = [(int(round(x)), int(round(y))) for x, y in pts]
    clean = [rounded[0]]
    for p in rounded[1:]:
        if p != clean[-1]:
            clean.append(p)
    if len(clean) > 1 and clean[-1] == clean[0]:
        clean.pop()
    if len(clean) < 3:
        return []
    # Re-verify signed area after integer rounding
    a2 = _ring_signed_area(clean)
    if abs(a2) < 4.0:
        return []
    if (want_ccw and a2 < 0) or (not want_ccw and a2 > 0):
        clean.reverse()
    return clean


def draw_geom_to_pen(geom, pen):
    if geom is None or geom.is_empty:
        return
    if isinstance(geom, MultiPolygon):
        polys = list(geom.geoms)
    elif isinstance(geom, Polygon):
        polys = [geom]
    else:
        return
    for poly in polys:
        if poly.area < 5.0:
            continue
        poly_s = poly.simplify(0.45, preserve_topology=True)
        sub_polys = list(poly_s.geoms) if isinstance(poly_s, MultiPolygon) else [poly_s]
        for sp in sub_polys:
            if sp.area < 5.0:
                continue
            ext = _prepare_ring(sp.exterior.coords, want_ccw=True)
            if ext:
                pen.moveTo(ext[0])
                for p in ext[1:]:
                    pen.lineTo(p)
                pen.closePath()
                for hole in sp.interiors:
                    h = _prepare_ring(hole.coords, want_ccw=False)
                    if h:
                        pen.moveTo(h[0])
                        for p in h[1:]:
                            pen.lineTo(p)
                        pen.closePath()


# =============================================================================
# 7. FONT ASSEMBLY & VALIDATION
# =============================================================================

def build_weight_font(spec: dict, out_path: Path) -> dict:
    builder = YonSoundGlyphBuilder(spec)
    lower = builder.build_lowercase()
    upper = builder.build_uppercase()
    digits = builder.build_digits()
    punct = builder.build_punctuation_and_symbols()
    ext = builder.build_extended_latin(lower, upper)

    all_glyphs: Dict[str, Tuple[Polygon, Optional[float], Optional[float]]] = {}
    all_glyphs.update(lower)
    all_glyphs.update(upper)
    all_glyphs.update(digits)
    all_glyphs.update(punct)
    all_glyphs.update(ext)

    # .notdef box
    notdef_outer = stem_rect(70, 0, 430, 620, 0)
    notdef_inner = stem_rect(135, 65, 365, 555, 0)
    notdef_geom = D(notdef_outer, notdef_inner)

    glyph_order = [".notdef", "space", "nbspace"] + sorted(
        {name for name in UNICODE_MAP.values() if name not in ("space", "nbspace")}
    )

    fb = FontBuilder(UPM, isTTF=False)
    fb.setupGlyphOrder(glyph_order)
    fb.setupCharacterMap(UNICODE_MAP)

    charstrings = {}
    metrics = {}

    for gname in glyph_order:
        if gname in ("space", "nbspace"):
            adv = spec["space_adv"]
            pen = T2CharStringPen(adv, None)
            charstrings[gname] = pen.getCharString()
            metrics[gname] = (adv, 0)
            continue
        if gname == ".notdef":
            adv = 500
            pen = T2CharStringPen(adv, None)
            draw_geom_to_pen(notdef_geom, pen)
            charstrings[gname] = pen.getCharString()
            metrics[gname] = (adv, 70)
            continue

        geom, lsb_opt, rsb_opt = all_glyphs[gname]
        if geom.is_empty:
            adv = 400
            pen = T2CharStringPen(adv, None)
            charstrings[gname] = pen.getCharString()
            metrics[gname] = (adv, 0)
            continue

        minx, miny, maxx, maxy = geom.bounds
        bw = maxx - minx

        if lsb_opt is None:
            # Tabular digit: center optically inside exact spec["digit_adv"]
            adv = int(spec["digit_adv"])
            lsb = int(round((adv - bw) * 0.5))
            geom_t = translate(geom, xoff=lsb - minx)
        else:
            lsb = int(round(lsb_opt))
            rsb = int(round(rsb_opt))
            geom_t = translate(geom, xoff=lsb - minx)
            adv = int(round(bw + lsb + rsb))

        pen = T2CharStringPen(adv, None)
        draw_geom_to_pen(geom_t, pen)
        charstrings[gname] = pen.getCharString()
        metrics[gname] = (adv, lsb)

    # Setup CFF & OpenType tables
    fb.setupCFF(
        psName=spec["ps_name"],
        fontInfo={
            "FullName": f"YonSound Sans {spec['name']}",
            "FamilyName": "YonSound Sans",
            "Weight": spec["name"],
            "Notice": "Copyright (c) 2026 YonSound. Custom UI Typeface.",
        },
        charStringsDict=charstrings,
        privateDict={"defaultWidthX": 0, "nominalWidthX": 0},
    )
    fb.setupHorizontalMetrics(metrics)
    fb.setupHorizontalHeader(ascent=ASCENT, descent=DESCENT, lineGap=LINE_GAP)

    # Proper Name Table (Windows/Mac/Android/JavaFX compatible family grouping)
    family_name = "YonSound Sans" if spec["name"] in ("Regular", "Bold") else f"YonSound Sans {spec['name']}"
    fb.setupNameTable({
        "familyName": family_name,
        "styleName": spec["subfamily"],
        "uniqueFontIdentifier": f"1.000;YONS;{spec['ps_name']}",
        "fullName": f"YonSound Sans {spec['name']}",
        "version": "Version 1.000",
        "psName": spec["ps_name"],
        "typographicFamily": "YonSound Sans",
        "typographicSubfamily": spec["typo_subfamily"],
        "copyright": "Copyright (c) 2026 YonSound",
        "manufacturer": "YonSound",
        "designer": "YonSound Branding",
    })

    fb.setupOS2(
        version=4,
        usWeightClass=spec["weight_class"],
        usWidthClass=5,
        fsType=0,
        fsSelection=spec["fsSelection"],
        sTypoAscender=ASCENT,
        sTypoDescender=DESCENT,
        sTypoLineGap=LINE_GAP,
        usWinAscent=ASCENT,
        usWinDescent=abs(DESCENT),
        sxHeight=int(X_H),
        sCapHeight=int(CAP_H),
        achVendID="YONS",
    )
    fb.setupPost(italicAngle=0, underlinePosition=-100, underlineThickness=55)
    fb.font["head"].macStyle = spec["macStyle"]

    # Add GPOS kerning via feaLib
    fea_code = build_kern_fea(set(glyph_order), spec["kern_scale"])
    addOpenTypeFeaturesFromString(fb.font, fea_code)

    out_path.parent.mkdir(parents=True, exist_ok=True)
    fb.save(str(out_path))

    return validate_font(out_path, spec)


def validate_font(font_path: Path, spec: dict) -> dict:
    """Comprehensive technical validation of generated OTF font."""
    font = TTFont(str(font_path))
    required_tables = ["head", "hhea", "maxp", "OS/2", "name", "cmap", "post", "CFF ", "hmtx", "GPOS"]
    missing = [t for t in required_tables if t not in font]
    assert not missing, f"Missing OpenType tables in {font_path.name}: {missing}"

    # Verify tabular digits 0-9 have identical advance width
    digit_names = ["zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"]
    digit_advs = {d: font["hmtx"].metrics[d][0] for d in digit_names}
    assert len(set(digit_advs.values())) == 1, f"Non-tabular digits in {font_path.name}: {digit_advs}"

    # Verify winding order (AreaPen > 0 for all non-empty glyphs in CFF)
    gs = font.getGlyphSet()
    bad_winding = []
    for gname in font.getGlyphOrder():
        if gname in ("space", "nbspace"):
            continue
        pen = AreaPen(gs)
        gs[gname].draw(pen)
        if pen.value <= 0:
            bad_winding.append((gname, pen.value))
    assert not bad_winding, f"Invalid CFF winding order in {font_path.name}: {bad_winding[:10]}"

    # Verify non-Latin scripts are NOT mapped in cmap (for automatic Android fallback)
    cmap = font.getBestCmap()
    non_latin_samples = [0x3042, 0xAC00, 0x4E2D, 0x0627, 0x1F3B5]  # あ, 가, 中, ا, 🎵
    mapped_non_latin = [hex(cp) for cp in non_latin_samples if cp in cmap]
    assert not mapped_non_latin, f"Non-Latin codepoints mapped: {mapped_non_latin}"

    # Count GPOS kern pairs
    gpos = font["GPOS"].table
    kern_pairs = 0
    for lookup in gpos.LookupList.Lookup:
        for st in lookup.SubTable:
            if hasattr(st, "PairSet"):
                kern_pairs += sum(len(ps.PairValueRecord) for ps in st.PairSet)

    return {
        "file": font_path.name,
        "weight": spec["name"],
        "weight_class": spec["weight_class"],
        "glyph_count": len(font.getGlyphOrder()),
        "cmap_count": len(cmap),
        "tabular_digit_adv": next(iter(digit_advs.values())),
        "kern_pairs": kern_pairs,
        "size_kb": round(font_path.stat().st_size / 1024.0, 1),
    }


# =============================================================================
# 8. SPECIMEN PREVIEW RENDERER
# =============================================================================

def render_specimen(fonts_dir: Path, out_png: Path):
    from PIL import Image, ImageDraw, ImageFont

    W_IMG, H_IMG = 2200, 2950
    BG_DARK = (14, 23, 34)       # Velvet Midnight #0E1722
    CARD_DARK = (22, 36, 52)     # Slate Card Dark #162434
    BORDER_DARK = (42, 64, 86)   # #2A4056
    FROST = (238, 245, 250)      # #EEF5FA
    ICE_MIST = (147, 188, 214)   # #93BCD6
    MUTED_DARK = (146, 172, 191) # #92ACBF

    BG_LIGHT = (242, 247, 251)   # Porcelain Mist #F2F7FB
    CARD_LIGHT = (250, 253, 254) # #FAFDFE
    INK = (22, 38, 51)           # #162633
    SLATE_BLUE = (71, 104, 124)  # #47687C

    img = Image.new("RGB", (W_IMG, H_IMG), BG_DARK)
    draw = ImageDraw.Draw(img)

    f_paths = {
        "Regular": str(fonts_dir / "YonSoundSans-Regular.otf"),
        "Medium": str(fonts_dir / "YonSoundSans-Medium.otf"),
        "SemiBold": str(fonts_dir / "YonSoundSans-SemiBold.otf"),
        "Bold": str(fonts_dir / "YonSoundSans-Bold.otf"),
    }

    def F(w, sz):
        return ImageFont.truetype(f_paths[w], sz)

    # Header
    y = 55
    draw.text((70, y), "YonSound Sans", font=F("Bold", 68), fill=FROST)
    draw.text((70, y + 84), "Acoustic-Geometric Humanist UI Typeface  ·  Regular / Medium / SemiBold / Bold  ·  Tabular 0–9  ·  GPOS Kern", font=F("Regular", 24), fill=ICE_MIST)

    # 1. Weight Cascade & Wordmark DNA comparison
    y = 215
    draw.rounded_rectangle([60, y, W_IMG - 60, y + 365], radius=22, fill=CARD_DARK, outline=BORDER_DARK, width=2)
    cy = y + 28
    for w_name, wc, sample in [
        ("Regular 400", "Regular", "yonsound  ·  Sedang diputar: Malam di Malang — 03:45 / 04:12"),
        ("Medium 500", "Medium", "yonsound  ·  Daftar Putar Favorit · Beyoncé, Céline, Björk, Sigur Rós"),
        ("SemiBold 600", "SemiBold", "yonsound  ·  Rekap Musik 2026 · Måneskin, Tiësto, Zoé, Dvořák"),
        ("Bold 700", "Bold", "yonsound  ·  Audio Resolusi Tinggi · 00:00 · 03:45 · 12:59"),
    ]:
        draw.text((95, cy + 8), w_name, font=F("SemiBold", 20), fill=ICE_MIST)
        draw.text((275, cy), sample, font=F(wc, 34), fill=FROST)
        cy += 82

    # 2. Full Glyph Set across all 4 weights
    y = 615
    draw.rounded_rectangle([60, y, W_IMG - 60, y + 1185], radius=22, fill=CARD_DARK, outline=BORDER_DARK, width=2)
    draw.text((95, y + 24), "COMPLETE GLYPH INVENTORY (4 WEIGHTS)", font=F("SemiBold", 20), fill=ICE_MIST)

    rows = [
        ("Uppercase", "A B C D E F G H I J K L M N O P Q R S T U V W X Y Z"),
        ("Lowercase", "a b c d e f g h i j k l m n o p q r s t u v w x y z"),
        ("Tabular 0–9 & ASCII", "0 1 2 3 4 5 6 7 8 9  ! \" # $ % & ' ( ) * + , - . / : ; < = > ? @ [ \\ ] ^ _ ` { | } ~"),
        ("UI & Currency", "· • … – — − × ÷ ¡ ¿ « » ‘ ’ “ ” ← → ↑ ↓ ✓ ✕ ° ± © ® ™ € £ ¥ ₩ ₹ ♪ ♫ § ¶"),
        ("Latin-1 Upper", "À Á Â Ã Ä Å Æ Ç È É Ê Ë Ì Í Î Ï Ð Ñ Ò Ó Ô Õ Ö Ø Ù Ú Û Ü Ý Þ ß"),
        ("Latin-1 Lower", "à á â ã ä å æ ç è é ê ë ì í î ï ð ñ ò ó ô õ ö ø ù ú û ü ý þ ÿ"),
        ("Latin Ext-A", "Ā ā Ă ă Ą ą Ć ć Č č Đ đ Ē ē Ę ę Ğ ğ İ ı Ł ł Ń ń Ō ō Œ œ Ř ř Ś ś Ş ş Š š Ū ū Ź ź Ż ż Ž ž"),
    ]

    gy = y + 68
    for w_name in ["Regular", "Medium", "SemiBold", "Bold"]:
        draw.text((95, gy), f"— {w_name}", font=F("Bold", 21), fill=ICE_MIST)
        gy += 32
        for lbl, txt in rows:
            draw.text((95, gy + 3), lbl, font=F("Medium", 16), fill=MUTED_DARK)
            draw.text((295, gy), txt, font=F(w_name, 24), fill=FROST)
            gy += 34
        gy += 14

    # 3. Tabular Numerals Alignment & Kerning Check (Dark vs Light UI Card)
    y = 1835
    # Left Card (Dark): Tabular Timer Alignment + Kerning Showcase
    draw.rounded_rectangle([60, y, 1080, y + 520], radius=22, fill=CARD_DARK, outline=BORDER_DARK, width=2)
    draw.text((95, y + 26), "TABULAR FIGURES ALIGNMENT (0–9 IDENTICAL WIDTH)", font=F("SemiBold", 19), fill=ICE_MIST)
    ty = y + 68
    for timer_line in [
        "00:00  /  03:45  ·  11:11  ·  12:59",
        "01:11  /  04:28  ·  22:22  ·  88:88",
        "09:58  /  07:04  ·  56:34  ·  90:12",
    ]:
        draw.text((95, ty), timer_line, font=F("Medium", 34), fill=FROST)
        ty += 48

    draw.text((95, ty + 22), "GPOS KERNING PAIRS CHECK", font=F("SemiBold", 19), fill=ICE_MIST)
    ty += 58
    draw.text((95, ty), "AV AW AY AT FA LT LV LY PA TA TO VA WA YA", font=F("SemiBold", 28), fill=FROST)
    draw.text((95, ty + 44), "Yo To Ta Te Tr Ty Va Ve Vo Wa We Wo", font=F("Medium", 28), fill=FROST)
    draw.text((95, ty + 88), "yonsound  fi fl rn ry ty  V. W. Y. T. r. f.", font=F("Regular", 28), fill=ICE_MIST)

    # Right Card (Light — Porcelain Mist): Real YonSound UI Size Ramp 11px–32px
    draw.rounded_rectangle([1115, y, W_IMG - 60, y + 520], radius=22, fill=BG_LIGHT, outline=(203, 219, 231), width=2)
    draw.text((1150, y + 26), "PORCELAIN MIST LIGHT UI  ·  SIZE RAMP 11px–32px", font=F("SemiBold", 19), fill=SLATE_BLUE)
    ry = y + 68
    ramp_items = [
        (32, "Bold", "Sedang Diputar · YonSound"),
        (24, "SemiBold", "Sigur Rós — Hoppípolla (Live)"),
        (20, "Medium", "Beyoncé · Céline Dion · Björk · Måneskin"),
        (16, "Medium", "Antrean Berikutnya · 03:45 · Audio FLAC 24-bit"),
        (14, "Regular", "Lirik tersinkronisasi · Ketuk untuk membuka layar penuh"),
        (12, "Regular", "Tiësto, Zoé, Antonín Dvořák — Album Kompilasi Akustik © 2026"),
        (11, "Regular", "11px metadata: 00:00 · 03:45 · 12:59 · Kualitas Tinggi · ♪ ♫ ✓"),
    ]
    for sz, wt, txt in ramp_items:
        draw.text((1150, ry), f"{sz}px", font=F("SemiBold", 14), fill=SLATE_BLUE)
        draw.text((1215, ry), txt, font=F(wt, sz), fill=INK)
        ry += max(sz + 24, 42)

    # 4. Large Contour & Counter Inspection Strip (Bold vs Regular)
    y = 2390
    draw.rounded_rectangle([60, y, W_IMG - 60, y + 500], radius=22, fill=CARD_DARK, outline=BORDER_DARK, width=2)
    draw.text((95, y + 26), "COUNTER & WINDING ORDER CLOSE-UP (REGULAR 400 vs BOLD 700)", font=F("SemiBold", 19), fill=ICE_MIST)
    draw.text((95, y + 72), "o a e d b p q g 0 4 6 8 9", font=F("Regular", 88), fill=FROST)
    draw.text((95, y + 188), "A B D O P Q R & @ % © ®", font=F("Regular", 82), fill=ICE_MIST)
    draw.text((95, y + 298), "o a e d b p q g 0 4 6 8 9", font=F("Bold", 88), fill=FROST)
    draw.text((95, y + 404), "A B D O P Q R & @ % © ®", font=F("Bold", 82), fill=ICE_MIST)

    out_png.parent.mkdir(parents=True, exist_ok=True)
    img.save(str(out_png), optimize=True)


# =============================================================================
# 9. MAIN CLI ENTRYPOINT
# =============================================================================

def main():
    out_root = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("output_fonts")
    out_root.mkdir(parents=True, exist_ok=True)

    results = []
    for spec in WEIGHTS:
        out_path = out_root / spec["filename"]
        res = build_weight_font(spec, out_path)
        results.append(res)
        print(
            f"[OK] {res['file']:28s} | wt={res['weight_class']} | "
            f"glyphs={res['glyph_count']} | cmap={res['cmap_count']} | "
            f"tab0-9={res['tabular_digit_adv']} | kern={res['kern_pairs']} | {res['size_kb']} KB"
        )

    specimen_path = out_root / "specimen-preview.png"
    render_specimen(out_root, specimen_path)
    print(f"[OK] Specimen rendered -> {specimen_path}")


if __name__ == "__main__":
    main()
