import math, sys
out = sys.argv[1]
# Optional second argument: path of the demo logo (seal without a mark, in brass), used by the
# dev and test configuration as tawqi.branding.logo.
logo = sys.argv[2] if len(sys.argv) > 2 else None
n, R, a = 24, 46, 3.2
pts = []
for i in range(360):
    t = math.radians(i)
    r = R + a * math.cos(n * t)
    pts.append(f"{50 + r * math.cos(t):.1f},{50 + r * math.sin(t):.1f}")
scallop = "M" + " L".join(pts) + "Z"
marks = {
    "valid": '<path d="M33 51 L45 63 L68 38" fill="none" stroke="#000" stroke-width="7" stroke-linecap="round" stroke-linejoin="round"/>',
    "void": '<path d="M37 37 L63 63 M63 37 L37 63" fill="none" stroke="#000" stroke-width="7" stroke-linecap="round"/>',
    "unknown": '<path d="M40 40 Q40 30 50 30 Q60 30 60 40 Q60 47 50 50 L50 56" fill="none" stroke="#000" stroke-width="7" stroke-linecap="round" stroke-linejoin="round"/><circle cx="50" cy="69" r="4.5" fill="#000"/>',
}
for name, mark in marks.items():
    svg = ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><defs><mask id="m">'
           f'<path d="{scallop}" fill="#fff"/>'
           '<circle cx="50" cy="50" r="37" fill="none" stroke="#000" stroke-width="1.6"/>'
           '<circle cx="50" cy="50" r="33" fill="none" stroke="#000" stroke-width=".6"/>'
           f'{mark}</mask></defs><rect width="100" height="100" fill="#000" mask="url(#m)"/></svg>')
    open(f"{out}/seal-{name}.svg", "w").write(svg)
if logo:
    svg = ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><defs><mask id="m">'
           f'<path d="{scallop}" fill="#fff"/>'
           '<circle cx="50" cy="50" r="37" fill="none" stroke="#000" stroke-width="1.6"/>'
           '<circle cx="50" cy="50" r="33" fill="none" stroke="#000" stroke-width=".6"/>'
           '</mask></defs><rect width="100" height="100" fill="#a8874a" mask="url(#m)"/></svg>')
    open(logo, "w").write(svg)
