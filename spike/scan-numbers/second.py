"""E02-08: time of a second OCR of only the amounts, on pages with a text layer. Runs in the locked container.

The places of the amounts come from the text layer. Each amount is cut out of the page picture (216 dpi) and read
again. One warm-up and 5 runs over all pages. Also prints how often picture and text layer do not agree.
"""
import json
import re
import statistics
import subprocess
import time
from concurrent.futures import ThreadPoolExecutor
from io import BytesIO

import numpy
import pypdfium2
from docling.datamodel.base_models import InputFormat
from PIL import Image

import measure

AMOUNT = re.compile(r"\d[\d']*\.\d\d(?![.\d])")
SCALE = 3


def crops(page) -> tuple[list[str], list[Image.Image]]:
    layer = page.get_textpage()
    text, height = "".join(layer.get_text_range(i, 1) or " " for i in range(layer.count_chars())), page.get_height()
    picture, known, parts = page.render(scale=SCALE).to_pil().convert("RGB"), [], []
    for found in AMOUNT.finditer(text):
        boxes = [layer.get_charbox(i, loose=True) for i in range(*found.span())]
        x0, y0 = min(b[0] for b in boxes) - 2, height - max(b[3] for b in boxes) - 1
        x1, y1 = max(b[2] for b in boxes) + 2, height - min(b[1] for b in boxes) + 1
        known.append(found.group())
        parts.append(picture.crop([round(v * SCALE) for v in (x0, y0, x1, y1)]))
    return known, parts


def tesseract(image: Image.Image, mode: int) -> str:
    data = BytesIO()
    image.save(data, "PNG")
    run = subprocess.run(["tesseract", "-", "-", "-l", "deu+eng", "--psm", str(mode)], input=data.getvalue(),
                         capture_output=True, check=True, env={**measure.os.environ, "OMP_THREAD_LIMIT": "1"})
    return run.stdout.decode()


def one_by_one(parts: list) -> list[str]:
    with ThreadPoolExecutor(4) as pool:
        return [t.strip() for t in pool.map(lambda p: tesseract(p, 7), parts)]


def one_strip(parts: list) -> list[str]:
    """All amounts of the page below each other in one picture."""
    gap = 14
    strip = Image.new("RGB", (max(p.width for p in parts) + 40, sum(p.height + gap for p in parts) + gap), "white")
    y = gap
    for part in parts:
        strip.paste(part, (20, y))
        y += part.height + gap
    lines = [t.strip() for t in tesseract(strip, 6).split("\n") if t.strip()]
    return lines if len(lines) == len(parts) else lines + [""] * len(parts)


def main() -> None:
    pipeline = next(iter(measure.converter("rapidocr", 216).initialized_pipelines.values()))
    reader = pipeline.ocr_model.reader

    def rapid(parts: list) -> list[str]:
        return [(reader(numpy.asarray(p), use_det=False, use_cls=False, use_rec=True).txts or ("",))[0] for p in parts]

    def plain(text: str) -> str:
        return re.sub(r"[^\d.]", "", text)

    # Positive control: another number in the picture than in the text layer must be seen.
    known, parts = crops(pypdfium2.PdfDocument("/work/in/text.pdf")[0])
    known[0] = "9" + known[0]
    if plain(rapid(parts)[0]) == plain(known[0]) or plain(one_by_one(parts)[0]) == plain(known[0]):
        raise SystemExit("a planted difference was not seen")
    print("a planted difference was seen", flush=True)
    for name, read in (("rapidocr, each amount", rapid), ("tesseract, each amount, 4 at a time", one_by_one),
                       ("tesseract, one strip", one_strip)):
        runs = []
        for number in range(6):
            seconds, differences, amounts, pages = [], [], 0, 0
            for page in pypdfium2.PdfDocument("/work/in/text.pdf"):
                begin = time.monotonic()
                known, parts = crops(page)
                texts = read(parts) if parts else []
                seconds.append(time.monotonic() - begin)
                wrong = [[k, t] for k, t in zip(known, texts) if plain(k) != plain(t)]
                differences += wrong
                amounts, pages = amounts + len(known), pages + bool(wrong)
            if number:
                runs.append(seconds)
        whole = [statistics.mean(r) for r in runs]
        print(json.dumps({"way": name, "amounts": amounts, "s_per_page_median_of_runs": round(statistics.median(whole), 2),
                          "slowest_run": round(max(whole), 2), "slowest_page": round(max(map(max, runs)), 2),
                          "amounts_that_differ": len(differences), "pages_with_a_difference": pages,
                          "samples": differences[:12]}, ensure_ascii=False), flush=True)


if __name__ == "__main__":
    main()
