import math, sys
# Interlaced sine bands, periodic in x so the tile repeats seamlessly (security-print border).
W, H = 360, 160
paths = []
for i in range(18):
    amp = 26 + 30 * math.sin(i * math.pi / 18)
    phase = i * math.pi / 9
    k = 2 if i % 2 == 0 else 3
    pts = []
    for x in range(0, W + 1, 3):
        t = 2 * math.pi * x / W
        y = H / 2 + amp * math.sin(k * t + phase) * math.cos(t - phase / 2)
        pts.append(f"{x},{y:.1f}")
    paths.append('<polyline points="' + " ".join(pts) + '"/>')
svg = (f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">'
       f'<g fill="none" stroke="#fff" stroke-opacity=".09" stroke-width=".8">' + "".join(paths) + '</g></svg>')
open(sys.argv[1], "w").write(svg)
