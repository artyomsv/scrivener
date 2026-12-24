"""The templates: text and layout of the TEST- papers. All names, amounts, dates and numbers are made up."""

import io
from pathlib import Path

import reportlab
from reportlab import rl_config
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen.canvas import Canvas

TEST_LINE = "TEST PAPER, NOT A REAL DOCUMENT"
WIDTH, HEIGHT = 595, 842  # A4 in points of 1/72 inch
LEFT, RIGHT = 56, WIDTH - 56
LINE_TOP, LINE_SIZE = 56, 16  # where the TEST line stands on each page

LETTER = (
  (
    "TEST-Absender",
    "TEST-Strasse 0, 0000 TEST-Ort",
    "",
    "TEST-Empfängerin",
    "TEST-Strasse 0, 0000 TEST-Ort",
    "",
    "Datum: 01.01.1970",
    "Nummer: TEST-0000",
    "",
    "# Übung für den Import",
    "",
    "Guten Tag",
    "",
    "Dieser Brief ist frei erfunden. Er prüft, ob die App Text, Umlaute und Zahlen",
    "richtig liest: Ä, Ö, Ü, ä, ö, ü, é, è und à.",
    "",
    "Der Betrag von CHF 0.01 wurde am 01.01.1970 gebucht. Der Übertrag beträgt",
    "CHF 0.00. Im englischen Teil steht dasselbe Datum als 1970-01-01.",
    "",
    "Die Fortsetzung steht auf der nächsten Seite.",
  ),
  (
    "# Fortsetzung",
    "",
    "Diese Seite gehört zum selben Brief. Auch hier gibt es nur zwei Beträge:",
    "CHF 0.00 und CHF 0.01.",
    "",
    "Freundliche Grüsse",
    "TEST-Absender",
  ),
)
TABLE = (
  ("Datum", "Text", "Betrag"),
  ("01.01.1970", "TEST-Eingang", "CHF 0.01"),
  ("01.01.1970", "TEST-Ausgang", "CHF 0.01"),
  ("01.01.1970", "TEST-Gebühr", "CHF 0.00"),
  ("01.01.1970", "TEST-Zins", "CHF 0.00"),
  ("01.01.1970", "TEST-Rückzahlung", "CHF 0.00"),
  ("", "Übertrag", "CHF 0.00"),
)
FORM = (
  ("Name", "TEST-Person"),
  ("Geburtsdatum", "01.01.1970"),
  ("Nummer", "TEST-0000"),
  ("Bruttobetrag", "CHF 0.01"),
  ("Abzüge", "CHF 0.00"),
  ("Nettobetrag", "CHF 0.01"),
)


def new_pdf() -> tuple[Canvas, io.BytesIO]:
  """A PDF whose bytes depend only on its content. Its date comes from SOURCE_DATE_EPOCH, see make.py."""
  rl_config.invariant = 1
  rl_config.useA85 = 0
  fonts = Path(reportlab.__file__).parent / "fonts"
  pdfmetrics.registerFont(TTFont("Text", str(fonts / "Vera.ttf")))
  pdfmetrics.registerFont(TTFont("Bold", str(fonts / "VeraBd.ttf")))
  buffer = io.BytesIO()
  pdf = Canvas(buffer, pagesize=(WIDTH, HEIGHT), pageCompression=0, invariant=1)
  for set_text in (pdf.setTitle, pdf.setAuthor, pdf.setSubject, pdf.setCreator, pdf.setProducer):
    set_text("TEST")
  return pdf, buffer


def write(pdf: Canvas, x: float, top: float, text: str, font: str = "Text", size: float = 10.5) -> None:
  pdf.setFont(font, size)
  pdf.drawString(x, HEIGHT - top, text)


def test_line(pdf: Canvas) -> None:
  write(pdf, LEFT, LINE_TOP, TEST_LINE, "Bold", LINE_SIZE)


def end_page(pdf: Canvas, number: int, count: int) -> None:
  test_line(pdf)
  pdf.line(LEFT, HEIGHT - LINE_TOP - 12, RIGHT, HEIGHT - LINE_TOP - 12)
  write(pdf, LEFT, HEIGHT - 40, f"Seite {number} von {count}", size=9)
  pdf.showPage()


def letter(pdf: Canvas) -> None:
  for number, lines in enumerate(LETTER, 1):
    for row, text in enumerate(lines):
      heading = text.startswith("# ")
      write(
        pdf,
        LEFT,
        110 + row * 18,
        text.removeprefix("# "),
        "Bold" if heading else "Text",
        13 if heading else 10.5,
      )
    end_page(pdf, number, len(LETTER))


def table(pdf: Canvas) -> None:
  write(pdf, LEFT, 110, "TEST-Aufstellung", "Bold", 13)
  for row, cells in enumerate(TABLE):
    top = 150 + row * 24
    font = "Bold" if row in (0, len(TABLE) - 1) else "Text"
    for x, text in zip((LEFT + 6, 190, 420), cells, strict=True):
      write(pdf, x, top, text, font)
    pdf.rect(LEFT, HEIGHT - top - 8, RIGHT - LEFT, 24)
  end_page(pdf, 1, 1)


def form(pdf: Canvas) -> None:
  write(pdf, LEFT, 110, "TEST-Formular", "Bold", 13)
  for row, (label, value) in enumerate(FORM):
    top = 150 + row * 46
    write(pdf, LEFT, top, label, size=8.5)
    pdf.rect(LEFT, HEIGHT - top - 28, 300, 22)
    write(pdf, LEFT + 6, top + 21, value, size=11.5)
  end_page(pdf, 1, 1)
