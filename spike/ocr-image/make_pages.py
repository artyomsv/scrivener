"""Draw 5 synthetic scan pages (300 dpi, grey, noise, slight turn) and write a tar file to standard output.

The pages are pictures only, without a text layer. They are cleaner than a real scan of printed paper,
so they prove that an engine works, not how well it reads.
"""
import io
import json
import sys
import tarfile

import numpy
from PIL import Image, ImageDraw, ImageFont

FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
TURN = [0.0, 0.4, -0.6, 0.8, -0.3]


def lines(page: int) -> list[str]:
    head = [f"TEST-SEITE-{page}", "TEST-Absender, TEST-Straße 1, 0000 TEST-Ort", "Datum: 1970-01-01"]
    body = [
        ["Bestätigung über Kinderbetreuungskosten", "Prüfung für das Jahr 1970", "Gebühr: CHF 0.01", "Übertrag: CHF 0.00"],
        ["Aufstellung der Beträge"],
        ["Schriftgröße klein und größer", "Zuschlag für Öffnung: CHF 0.01", "Rückzahlung: CHF 0.00", "Referenz TEST-0000001"],
        ["Ärztliche Behandlung", "Kosten: CHF 0.01", "Vergütung: CHF 0.00", "Selbstbehalt: CHF 0.01"],
        ["Spendenbestätigung", "Empfänger: TEST-Verein", "Betrag: CHF 0.01", "Freundliche Grüße"],
    ]
    return head + body[page - 1]


def table() -> list[list[str]]:
    return [["Bezeichnung", "Anzahl", "Betrag CHF"]] + [[f"TEST-Zeile {n}", str(n), "0.01"] for n in range(1, 9)]


def draw(page: int, random: numpy.random.Generator) -> tuple[Image.Image, str]:
    image = Image.new("L", (2480, 3508), 250)
    pen = ImageDraw.Draw(image)
    y, texts = 260, lines(page)
    for number, text in enumerate(texts):
        size = 38 if page == 3 and number > 3 else 50
        pen.text((250, y), text, fill=25, font=ImageFont.truetype(FONT, size))
        y += 120
    if page == 2:
        font = ImageFont.truetype(FONT, 46)
        columns = [250, 1150, 1600, 2230]
        for row in table():
            for column, text in enumerate(row):
                pen.rectangle((columns[column], y, columns[column + 1], y + 100), outline=60, width=3)
                pen.text((columns[column] + 25, y + 20), text, fill=25, font=font)
            y += 100
            texts = texts + row
    image = image.rotate(TURN[page - 1], resample=Image.Resampling.BICUBIC, fillcolor=250)
    noise = random.normal(0, 9, (3508, 2480))
    return Image.fromarray(numpy.clip(numpy.asarray(image) + noise, 0, 255).astype("uint8")), "\n".join(texts)


def main() -> None:
    random = numpy.random.default_rng(1970)
    pages = [draw(number, random) for number in range(1, 6)]
    pdf = io.BytesIO()
    pages[0][0].save(pdf, "PDF", resolution=300, save_all=True, append_images=[p[0] for p in pages[1:]])
    files = {"pages.pdf": pdf.getvalue(), "truth.json": json.dumps([p[1] for p in pages]).encode()}
    with tarfile.open(fileobj=sys.stdout.buffer, mode="w|") as archive:
        for name, data in files.items():
            entry = tarfile.TarInfo(name)
            entry.size = len(data)
            archive.addfile(entry, io.BytesIO(data))


if __name__ == "__main__":
    main()
