"""Text and layout of the TEST- pages. Pure functions: no file, no clock, only the seed."""
import random
import re
import unicodedata

from reportlab.pdfbase.pdfmetrics import stringWidth

TEST_LINE = "TEST PAPER, NOT A REAL DOCUMENT"
WIDTH, HEIGHT = 595.2756, 841.8898  # A4 in points
LEFT, RIGHT = 56.0, WIDTH - 56.0
TEMPLATES = ("letter", "table", "form", "small")
FONTS = ("DejaVuSans", "DejaVuSerif", "DejaVuSansMono")

# {n} count, {m} number in the form of an amount, {r} reference, {a} amount, {d} date
SENTENCES = (
  "Die Prüfung der Zähler in Raum {n} dauert {n} Minuten.",
  "Für die Übung wurden {n} Blätter und {n} Umschläge gezählt.",
  "Der Schlüssel {r} gehört zur Tür im Untergeschoss.",
  "Am {d} wurde der Wert {m} in das Übungsheft geschrieben.",
  "Bitte prüfen Sie den Betrag von {a} auf dieser Seite.",
  "Größere Mengen, zum Beispiel {n} Stück, stehen in der Tabelle.",
  "Zwölf Bögen Papier wiegen in dieser Übung {m} Einheiten.",
  "Die Nummer {r} ist frei erfunden und gehört niemandem.",
  "Öffnen Sie zuerst Fach {n}, danach Fach {n} und zuletzt Fach {n}.",
  "Ärzte, Köche und Gärtner lesen denselben Übungstext.",
  "Übrige Blätter gehören zurück in die Schublade {n}.",
  "Das Café schließt um 0 Uhr, die Straße bleibt offen.",
  "Der gemessene Wert ändert sich von {m} auf {m}.",
  "Diese Übung kostet {a} und läuft bis zum {d}.",
  "Hier stehen ähnliche Ziffern: {n}, {n}, {n} und {n}.",
  "Ein höherer Wert als {m} ist möglich, aber nicht nötig.",
)
ITEMS = (
  "Büroklammern", "Blätter für Übungen", "Schlüssel, geprüft", "Kästchen, grün", "Würfel aus Holz",
  "Bögen, größer als A4", "Zähler für Räume", "Türschilder", "Körbe, stapelbar", "Lösungsblätter",
  "Fächer, beschriftet", "Stühle, zurückgegeben", "Äpfel aus Papier", "Öllampe ohne Öl",
)
# Label and kind of value, so that a label with "Betrag" only stands at CHF 0.00 or 0.01
LABELS = (
  ("Prüfnummer", "r"), ("Datum der Übung", "d"), ("Anzahl Blätter", "n"), ("Größe in Einheiten", "m"),
  ("Rückgabe bis", "d"), ("Betrag für die Übung", "a"), ("Schlüsselnummer", "r"), ("Übertrag von Seite", "n"),
  ("Zusätzlicher Betrag", "a"), ("Gemessener Wert", "m"),
)

NUMBER = re.compile(r"(?P<amount>CHF \d+\.\d\d)|(?P<date>1970-01-01|01\.01\.1970)|(?P<reference>TEST-(?:PAGE-)?\d+)"
                    r"|(?P<decimal>\d[\d']*\.\d\d)|(?P<count>\d+)")


class Page:
  """The parts of one page, in reading order. y counts from the top edge."""

  def __init__(self, number: int, template: str, font: str) -> None:
    self.number, self.template, self.font = number, template, font
    self.cells: list[dict] = []
    self.rects: list[tuple[float, float, float, float]] = []
    self.row = 0

  def new_row(self) -> None:
    self.row += 1

  def cell(self, x: float, y: float, text: str, size: float, bold: bool = False, comb: float = 0) -> None:
    font = self.font + ("-Bold" if bold else "")
    width = comb * len(text) if comb else stringWidth(text, font, size)
    if x + width > RIGHT + 0.5:
      raise ValueError(f"page {self.number}: text leaves the page: {text}")
    self.cells.append({
      "row": self.row, "text": text, "x": x, "y": y, "size": size, "font": font, "comb": comb,
      "box": [round(v, 2) for v in (x, y - 0.93 * size, x + width, y + 0.24 * size)],
    })

  def line(self, x: float, y: float, text: str, size: float, bold: bool = False) -> None:
    self.new_row()
    self.cell(x, y, text, size, bold)

  def text(self) -> str:
    """One line per row, cells of a row separated by a tab."""
    rows: dict[int, list[str]] = {}
    for cell in self.cells:
      rows.setdefault(cell["row"], []).append(cell["text"])
    return unicodedata.normalize("NFC", "".join("\t".join(cells) + "\n" for cells in rows.values()))

  def truth(self) -> dict:
    lines = [{"row": c["row"], "text": c["text"], "size": c["size"], "comb": bool(c["comb"]), "box": c["box"],
              "numbers": numbers(c["text"])} for c in self.cells]
    return {"page": self.number, "id": page_id(self.number), "template": self.template, "font": self.font,
            "widthPt": WIDTH, "heightPt": HEIGHT, "cells": lines}


def page_id(number: int) -> str:
  return f"TEST-PAGE-{number:04d}"


def numbers(text: str) -> list[dict]:
  """Each number with its kind, so that digits in amounts can be counted apart."""
  return [{"kind": m.lastgroup, "text": m.group(), "digits": re.sub(r"\D", "", m.group())}
          for m in NUMBER.finditer(text)]


def _count(rnd: random.Random) -> str:
  return str(rnd.randrange(1, 10 ** rnd.randrange(1, 6)))


def _decimal(rnd: random.Random) -> str:
  return f"{rnd.randrange(100, 10 ** rnd.randrange(4, 9)) / 100:,.2f}".replace(",", "'")


def _reference(rnd: random.Random) -> str:
  return f"TEST-{rnd.randrange(10 ** 8):08d}"


def _amount(rnd: random.Random) -> str:
  return rnd.choice(("CHF 0.00", "CHF 0.01"))


def _date(rnd: random.Random) -> str:
  return rnd.choice(("1970-01-01", "01.01.1970"))


MAKERS = {"n": _count, "m": _decimal, "r": _reference, "a": _amount, "d": _date}


def _sentence(rnd: random.Random) -> str:
  # The hard space keeps "CHF 0.01" on one line. It is a normal space on the page.
  return re.sub(r"\{(\w)\}", lambda m: MAKERS[m[1]](rnd).replace(" ", "\u00a0"), rnd.choice(SENTENCES))


def _paragraph(page: Page, text: str, x: float, y: float, width: float, size: float) -> float:
  line = ""
  for word in text.split(" "):
    longer = f"{line} {word}".strip()
    if line and stringWidth(longer.replace("\u00a0", " "), page.font, size) > width:
      page.line(x, y, line.replace("\u00a0", " "), size)
      y += size * 1.45
      line = word
    else:
      line = longer
  page.line(x, y, line.replace("\u00a0", " "), size)
  return y + size * 1.45


def _letter(page: Page, rnd: random.Random) -> None:
  for i, text in enumerate(("TEST-Absender", "TEST-Straße 1", "0000 TEST-Örtchen")):
    page.line(LEFT, 120 + i * 14, text, 10)
  for i, text in enumerate(("TEST-Empfängerin", "TEST-Gässchen 2", "0000 TEST-Dörfchen")):
    page.line(320, 170 + i * 14, text, 10)
  page.line(LEFT, 235, f"Datum: {_date(rnd)}", 10)
  page.line(LEFT, 262, f"Übungsbrief {_reference(rnd)}", 12, bold=True)
  y = 290.0
  while y < 660:
    y = _paragraph(page, " ".join(_sentence(rnd) for _ in range(3)), LEFT, y, RIGHT - LEFT, 10) + 8
  page.line(LEFT, 745, "Freundliche Grüße", 10)
  page.line(LEFT, 759, "TEST-Person für Übungen", 10)


def _table(page: Page, rnd: random.Random) -> None:
  page.line(LEFT, 120, f"Übungstabelle {_reference(rnd)}", 12, bold=True)
  columns = (LEFT, 90.0, 232.0, 316.0, 380.0, 466.0, RIGHT)
  rows = [("Nr.", "Bezeichnung", "Prüfnummer", "Stück", "Messwert", "Betrag")]
  rows += [(str(i), rnd.choice(ITEMS), _reference(rnd), _count(rnd), _decimal(rnd), _amount(rnd))
           for i in range(1, 29)]
  size, height = 8.0, 20.0
  for i, row in enumerate(rows):
    y = 138 + i * height
    page.new_row()
    for j, text in enumerate(row):
      page.rects.append((columns[j], y, columns[j + 1] - columns[j], height))
      right = i > 0 and j in (0, 3, 4, 5)
      font = page.font + ("" if i else "-Bold")
      x = columns[j + 1] - 5 - stringWidth(text, font, size) if right else columns[j] + 5
      page.cell(x, y + 13.5, text, size, bold=i == 0)
  page.line(LEFT, 740, f"Übertrag auf die nächste Seite: {_amount(rnd)}", 9, bold=True)


def _form(page: Page, rnd: random.Random) -> None:
  page.line(LEFT, 120, "Übungsformular für Prüfzwecke", 12, bold=True)
  y = 140.0
  for i in range(11):
    page.rects.append((LEFT, y, 235, 44))
    label, kind = rnd.choice(LABELS)
    page.line(LEFT + 5, y + 11, f"{i + 1}. {label}", 7)
    page.line(LEFT + 5, y + 32, MAKERS[kind](rnd), 11)
    digits = f"{rnd.randrange(10 ** 11):011d}"
    page.line(305, y + 11, f"{i + 1}. Ziffern, einzeln in Kästchen", 7)
    for j in range(len(digits)):
      page.rects.append((305 + j * 19, y + 16, 19, 24))
    page.new_row()
    page.cell(305, y + 33, digits, 12, comb=19)
    y += 52
  _paragraph(page, _sentence(rnd) + " " + _sentence(rnd), LEFT, y + 16, RIGHT - LEFT, 8)


def _small(page: Page, rnd: random.Random) -> None:
  page.line(LEFT, 120, f"Übungstext in zwei Spalten, {_reference(rnd)}", 12, bold=True)
  for x in (LEFT, 308.0):
    y = 145.0
    while y < 690:
      y = _paragraph(page, " ".join(_sentence(rnd) for _ in range(3)), x, y, RIGHT - 308.0, 7) + 6


def make_page(seed: int, number: int, marker: str = "") -> Page:
  """Page n is the same in each set. Only seed, number and marker decide about it."""
  template = TEMPLATES[(number - 1) % len(TEMPLATES)]
  page = Page(number, template, FONTS[(number - 1) % len(FONTS)])
  page.line(LEFT, 60, TEST_LINE, 13, bold=True)
  page.line(LEFT, 78, page_id(number), 9)
  if marker:
    page.line(LEFT, 94, marker, 9)
  {"letter": _letter, "table": _table, "form": _form, "small": _small}[template](
    page, random.Random(f"{seed}/{number}"))
  page.line(LEFT, 800, TEST_LINE, 8)
  return page
