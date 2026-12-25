"""E02-08: the five tests of part 05, section 6.1, on each page, and the size of the page images of section 6.3.

  layer.py <out.json> <kind>=<file.pdf> [...]
"""
import io
import json
import statistics
import sys
import unicodedata

import pypdfium2
import pypdfium2.raw as c
from PIL import Image

SIDE = 2000


def tests(page) -> dict:
    layer, (width, height) = page.get_textpage(), page.get_size()
    left, bottom, right, top = page.get_mediabox()
    total = usual = unknown = hidden = invisible = outside = small = 0
    for at in range(layer.count_chars()):
        code = c.FPDFText_GetUnicode(layer, at)
        if c.FPDFText_IsGenerated(layer, at) == 1 or chr(code).isspace():
            continue
        total += 1
        no_value = c.FPDFText_HasUnicodeMapError(layer, at) == 1 or code in (0, 0xFFFD) or 0xE000 <= code <= 0xF8FF
        unknown += no_value
        usual += not no_value and unicodedata.category(chr(code))[0] in "LNPS"
        thing = c.FPDFText_GetTextObject(layer, at)
        mode = c.FPDFTextObj_GetTextRenderMode(thing)
        x0, y0, x1, y1 = layer.get_charbox(at, loose=True)
        matrix = c.FS_MATRIX()
        c.FPDFText_GetMatrix(layer, at, matrix)
        size = c.FPDFText_GetFontSize(layer, at) * (matrix.c ** 2 + matrix.d ** 2) ** 0.5
        flags = (mode in (3, 7), x1 < left or x0 > right or y1 < bottom or y0 > top, size < 2)
        invisible, outside, small = invisible + flags[0], outside + flags[1], small + flags[2]
        hidden += any(flags)
    # Share of the page under pictures, on a grid of 100 x 100 points, so that two pictures on one place count once.
    grid = set()
    for thing in page.get_objects(filter=[c.FPDF_PAGEOBJ_IMAGE], max_depth=5):
        x0, y0, x1, y1 = thing.get_bounds()
        for i in range(100):
            for j in range(100):
                if x0 <= left + (i + .5) * (right - left) / 100 <= x1 and y0 <= bottom + (j + .5) * (top - bottom) / 100 <= y1:
                    grid.add((i, j))
    share = {k: round(100 * v / max(total, 1), 2) for k, v in
             {"usual": usual, "unknown": unknown, "hidden": hidden, "invisible": invisible, "outside": outside, "small": small}.items()}
    pictures = len(grid) / 100
    failed = [name for name, bad in (
        ("50 characters", total < 50), ("95% usual", total and share["usual"] < 95), ("1% unknown", share["unknown"] > 1),
        ("5% hidden", share["hidden"] > 5), ("pictures and 300", pictures > 50 and total < 300)) if bad]
    return {"characters": total, **share, "pictures": pictures, "failed": failed, "choice": "OCR" if failed else "TEXT_LAYER"}


def images(page) -> dict:
    width, height = page.get_size()
    picture = page.render(scale=SIDE / max(width, height)).to_pil().convert("RGB")
    if max(picture.size) > SIDE:
        picture.thumbnail((SIDE, SIDE), Image.Resampling.LANCZOS)
    sizes = {"width": picture.size[0], "height": picture.size[1]}
    for name, image, options in (("png", picture, {"format": "PNG"}), ("png_grey", picture.convert("L"), {"format": "PNG"}),
                                 ("jpeg85", picture, {"format": "JPEG", "quality": 85}),
                                 ("jpeg70", picture, {"format": "JPEG", "quality": 70})):
        buffer = io.BytesIO()
        image.save(buffer, **options)
        sizes[name] = buffer.tell()
    sizes["by_rule"] = sizes["png"] if sizes["png"] < 500_000 else sizes["jpeg85"]
    return sizes


def main() -> None:
    result = {}
    for entry in sys.argv[2:]:
        kind, path = entry.split("=", 1)
        rows = [{"page": i + 1, **tests(p), **images(p)} for i, p in enumerate(pypdfium2.PdfDocument(path))]
        result.setdefault(kind, []).extend(rows)
    for kind, rows in result.items():
        print(kind, len(rows), "pages |", "text layer:", sum(r["choice"] == "TEXT_LAYER" for r in rows), "OCR:",
              sum(r["choice"] == "OCR" for r in rows), "| tests failed:", sorted({f for r in rows for f in r["failed"]}))
        for key in ("characters", "usual", "unknown", "hidden", "pictures", "png", "png_grey", "jpeg85", "jpeg70", "by_rule"):
            values = [r[key] for r in rows]
            print(f"   {key}: smallest {min(values)}, median {statistics.median(values)}, largest {max(values)}")
    with open(sys.argv[1], "w") as file:
        json.dump(result, file, indent=1)


if __name__ == "__main__":
    main()
