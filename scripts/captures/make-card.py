"""Carte SD factice pour les captures : JPEG synthétiques (aucune vraie photo) en noms 8.3 Sony."""
import sys, math, random
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

out = Path(sys.argv[1]) / "DCIM" / "100MSDCF"
out.mkdir(parents=True, exist_ok=True)
random.seed(6000)
PALETTES = [((238,120,40),(44,44,44)), ((197,186,170),(128,109,97)), ((90,140,190),(20,30,50)),
            ((240,200,120),(60,40,30)), ((120,170,110),(30,50,35)), ((200,90,80),(40,25,30))]
for i, (sky, ground) in enumerate(PALETTES * 2):
    w, h = 1200, 800
    im = Image.new("RGB", (w, h))
    d = ImageDraw.Draw(im)
    for y in range(h):
        t = y / h
        c = tuple(int(sky[k] * (1 - t) + ground[k] * t) for k in range(3))
        d.line([(0, y), (w, y)], fill=c)
    hz = int(h * (0.45 + 0.2 * random.random()))
    pts = [(0, h)] + [(x, hz + int(60 * math.sin(x / (90 + 40 * i) + i))) for x in range(0, w + 20, 20)] + [(w, h)]
    d.polygon(pts, fill=tuple(int(v * 0.55) for v in ground))
    cx, cy = random.randint(150, w - 150), random.randint(80, hz - 60)
    d.ellipse([cx - 45, cy - 45, cx + 45, cy + 45], fill=(255, 236, 200))
    im = im.filter(ImageFilter.GaussianBlur(1.2))
    im.save(out / f"DSC{1001 + i:05d}.JPG", quality=85)
print(out)
