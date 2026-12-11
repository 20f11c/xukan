def lin(c):
    c = c / 255
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4

def lum(hexs):
    h = hexs.lstrip('#')
    r, g, b = (int(h[i:i+2], 16) for i in (0, 2, 4))
    return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)

def ratio(a, b):
    la, lb = lum(a), lum(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)

pairs = [
    ("ink on white", "#1d1d1f", "#ffffff"),
    ("ink-2 on white", "#424245", "#ffffff"),
    ("sec on white", "#6e6e73", "#ffffff"),
    ("sec on panel", "#6e6e73", "#f5f5f7"),
    ("sec on dark", "#86868b", "#1d1d1f"),
    ("end-sub on dark", "#a1a1a6", "#1d1d1f"),
    ("link blue on white", "#0066cc", "#ffffff"),
    ("link blue on panel", "#0066cc", "#f5f5f7"),
    ("white on btn blue", "#ffffff", "#0071e3"),
    ("dark-link on dark", "#2997ff", "#1d1d1f"),
    ("green status on panel", "#1a7f37", "#f5f5f7"),
    ("green status on white", "#1a7f37", "#ffffff"),
    ("hairline line on white", "#d2d2d7", "#ffffff"),
    ("hairline line on panel", "#d2d2d7", "#f5f5f7"),
]
for name, fg, bg in pairs:
    print(f"{name:26s} {ratio(fg, bg):5.2f}:1")
