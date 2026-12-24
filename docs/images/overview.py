# Copyright 2026 Brian Lantz
# SPDX-License-Identifier: Apache-2.0
"""Writes the README's graphic, light and dark, from one drawing: python3 docs/images/overview.py"""
from pathlib import Path

OUT = Path(__file__).resolve().parent
THEMES = {
    "light": dict(bg="#ffffff", card="#f6f8fa", line="#d0d7de", text="#1f2328", muted="#59636e",
                  accent="#0969da", good="#1a7f37", goodsoft="#dafbe1", warn="#9a6700", bad="#cf222e"),
    "dark": dict(bg="#0d1117", card="#151b23", line="#3d444d", text="#f0f6fc", muted="#9198a1",
                 accent="#4493f8", good="#3fb950", goodsoft="#12261e", warn="#d29922", bad="#f85149"),
}
SANS = "-apple-system, BlinkMacSystemFont, 'Segoe UI', Helvetica, Arial, sans-serif"
MONO = "ui-monospace, SFMono-Regular, 'SF Mono', Menlo, Consolas, monospace"
W, H = 960, 350
SIDE_X, SIDE_W, SIDE_H = 12, 190, 64
BOX_W, BOX_H, GAP, FIRST, TOP = 160, 88, 24, 238, 140
SIDES = [  # y, argument, what it is
    (112, "base", "a commit, a release or a jar"),
    (192, "current", "your checkout as it is"),
]
STEPS = [
    ("Read the API", "public and protected,", "from the class files"),
    ("Compare", "every type and member,", "old against new"),
    ("Find the callers", "lines in the dependents", "that use what breaks"),
    ("Verdict", "one word on the last", "line, for a gate"),
]
CLASSES = [("binary break", "bad", 108), ("source break", "warn", 108), ("behaviour risk", "warn", 116),
           ("safe", "good", 56)]


def draw(c):
    o = []
    a = o.append
    a(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W}" height="{H}" role="img" '
      f'aria-labelledby="t d">')
    a('<title id="t">api-compat-mcp: what a library change breaks, and whom</title>')
    a('<desc id="d">api_compare takes an earlier version (a commit, a release or a jar) and a later one (your '
      'checkout as it is), reads the public API from the class files of both, compares every type and member, '
      'sorts each difference into binary break, source break, behaviour risk or safe, finds the lines in the '
      'dependent repositories that use what breaks, and ends with a verdict.</desc>')
    a(f'<rect x="0.5" y="0.5" width="{W-1}" height="{H-1}" rx="12" fill="{c["bg"]}" stroke="{c["line"]}"/>')
    # Mark: two versions of one shape, the later one a notch different.
    a(f'<g transform="translate(28,26)">'
      f'<rect width="44" height="44" rx="10" fill="{c["accent"]}"/>'
      f'<path d="M11 14h9v16h-9z M24 14h9v10h-4v6h-5z" fill="none" stroke="#ffffff" stroke-width="2.6" '
      f'stroke-linejoin="round"/></g>')
    a(f'<text x="86" y="46" font-family="{SANS}" font-size="26" font-weight="700" fill="{c["text"]}">'
      f'api-compat-mcp</text>')
    a(f'<text x="86" y="68" font-family="{SANS}" font-size="14.5" fill="{c["muted"]}">'
      f'What a Java library change breaks, and whom, before it is pushed</text>')
    mid = TOP + BOX_H / 2
    join = SIDE_X + SIDE_W + 18
    for y, arg, what in SIDES:
        a(f'<rect x="{SIDE_X}" y="{y}" width="{SIDE_W}" height="{SIDE_H}" rx="10" fill="{c["card"]}" '
          f'stroke="{c["line"]}" stroke-width="1.25"/>')
        a(f'<text x="{SIDE_X + SIDE_W / 2}" y="{y + 27}" text-anchor="middle" font-family="{MONO}" font-size="15" '
          f'font-weight="600" fill="{c["accent"]}">{arg}</text>')
        a(f'<text x="{SIDE_X + SIDE_W / 2}" y="{y + 47}" text-anchor="middle" font-family="{SANS}" '
          f'font-size="12.5" fill="{c["text"]}">{what}</text>')
        a(f'<path d="M{SIDE_X + SIDE_W + 3} {y + SIDE_H / 2} H{join} V{mid}" fill="none" stroke="{c["muted"]}" '
          f'stroke-width="1.5"/>')
    a(f'<path d="M{join} {mid} H{FIRST - 8}" stroke="{c["muted"]}" stroke-width="1.5"/>')
    a(f'<path d="M{FIRST - 9} {mid - 5} L{FIRST - 1} {mid} L{FIRST - 9} {mid + 5} Z" fill="{c["muted"]}"/>')
    xs = [FIRST + i * (BOX_W + GAP) for i in range(len(STEPS))]
    for i, (title, one, two) in enumerate(STEPS):
        x = xs[i]
        last = i == len(STEPS) - 1
        fill, edge, name = (c["goodsoft"], c["good"], c["good"]) if last else (c["card"], c["line"], c["accent"])
        a(f'<rect x="{x}" y="{TOP}" width="{BOX_W}" height="{BOX_H}" rx="10" fill="{fill}" stroke="{edge}" '
          f'stroke-width="1.25"/>')
        a(f'<text x="{x + BOX_W / 2}" y="{TOP + 30}" text-anchor="middle" font-family="{SANS}" font-size="15.5" '
          f'font-weight="700" fill="{name}">{title}</text>')
        a(f'<text x="{x + BOX_W / 2}" y="{TOP + 53}" text-anchor="middle" font-family="{SANS}" font-size="12.5" '
          f'fill="{c["text"]}">{one}</text>')
        a(f'<text x="{x + BOX_W / 2}" y="{TOP + 70}" text-anchor="middle" font-family="{SANS}" font-size="12.5" '
          f'fill="{c["text"]}">{two}</text>')
        if not last:
            ax = x + BOX_W
            a(f'<path d="M{ax + 3} {mid} H{ax + GAP - 8}" stroke="{c["muted"]}" stroke-width="1.5"/>')
            a(f'<path d="M{ax + GAP - 9} {mid - 5} L{ax + GAP - 1} {mid} L{ax + GAP - 9} {mid + 5} Z" '
              f'fill="{c["muted"]}"/>')
    # What the comparison sorts each difference into.
    cx = xs[1] + BOX_W / 2
    total = sum(w for _, _, w in CLASSES) + 8 * (len(CLASSES) - 1)
    py = TOP + BOX_H + 26
    a(f'<path d="M{cx} {TOP + BOX_H + 1} V{py - 1}" stroke="{c["muted"]}" stroke-width="1.5" stroke-dasharray="4 4"/>')
    x = cx - total / 2
    for label, colour, w in CLASSES:
        a(f'<rect x="{x}" y="{py}" width="{w}" height="26" rx="13" fill="{c["bg"]}" stroke="{c[colour]}" '
          f'stroke-width="1.25"/>')
        a(f'<text x="{x + w / 2}" y="{py + 17.5}" text-anchor="middle" font-family="{SANS}" font-size="12.5" '
          f'font-weight="600" fill="{c[colour]}">{label}</text>')
        x += w + 8
    a(f'<text x="{W / 2}" y="{H - 20}" text-anchor="middle" font-family="{MONO}" font-size="12" fill="{c["muted"]}">'
      f'SAME  ·  COMPATIBLE  ·  BREAKS_UNUSED  ·  BREAKS_REACH_DEPENDENTS</text>')
    a('</svg>')
    return "\n".join(o) + "\n"


for name, colours in THEMES.items():
    open(f"{OUT}/overview-{name}.svg", "w").write(draw(colours))
print("written")
