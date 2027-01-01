import time
from PIL import Image, ImageDraw, ImageFont
from tests.test_fax import packed
from docproc import fax
for dpi in (300, 600):
    w, h = 8.27 * dpi, 11.7 * dpi
    p = Image.new("1", (int(w), int(h)), 1); d = ImageDraw.Draw(p); f = ImageFont.load_default(dpi / 7)
    for y in range(0, int(h), int(dpi / 6)): d.text((dpi / 3, y), "TEST CHF 0.01 1970-01-01 CANARY " * 4, 0, font=f)
    for k in ("each row from the one above", "each row alone"):
        data = packed(p, k); t = time.monotonic(); fax.check(data, *p.size, -1 if "above" in k else 0, is_aligned=False)
        print("FAX", dpi, p.size, k, len(data), "bytes", round(time.monotonic() - t, 2), "s", flush=True)
