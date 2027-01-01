"""T-DOC-17: reads pages of made PDF files: characters, turn, pictures, form fields and notes."""

from collections.abc import Iterator
from pathlib import Path

import pypdfium2
import pytest
from pypdfium2 import PdfDocument, PdfiumError

from docproc.pdf_page import Reading, read_page
from docproc.text_layer import Choice
from tests.pdfs import OWN, form, letters, pdf, text
from tests.samples import ROOT

MADE = ROOT / "testdata" / "made"
LINE = "TEST line with more than fifty characters, so that it counts"
PICTURE = b"q 300 0 0 200 100 300 cm /X6 Do Q\n"


def read(data: bytes) -> Reading:
    document = PdfDocument(data)
    try:
        return read_page(document, 0)
    finally:
        document.close()


def made(name: str) -> Iterator[Reading]:
    document = PdfDocument(MADE / name)
    try:
        for at in range(len(document)):
            yield read_page(document, at)
    finally:
        document.close()


def blocks(reading: Reading) -> list[tuple[str, str]]:
    assert reading.text
    whole = reading.text.text
    return [
        (one["kind"], whole[one["start"] : one["start"] + one["length"]])
        for one in reading.text.blocks
    ]


# --- The made files


@pytest.mark.covers("FR-22")
def test_the_made_letter() -> None:
    first, second = made("TEST-letter.pdf")

    assert (first.choice, first.turned) == (Choice.TEXT_LAYER, 0)
    assert blocks(first)[0] == ("TITLE", "TEST PAPER, NOT A REAL DOCUMENT")
    assert ("TITLE", "Übung für den Import") in blocks(first)
    assert (
        "TEXT",
        "Der Betrag von CHF 0.01 wurde am 01.01.1970 gebucht. Der Übertrag beträgt\n"
        "CHF 0.00. Im englischen Teil steht dasselbe Datum als 1970-01-01.",
    ) in blocks(first)
    assert blocks(first)[-1] == ("FOOTER", "Seite 1 von 2")
    assert blocks(second)[-1] == ("FOOTER", "Seite 2 von 2")


@pytest.mark.covers("FR-22")
def test_the_made_table() -> None:
    table = next(
        text
        for page in made("TEST-several-papers.pdf")
        for kind, text in blocks(page)
        if kind == "TABLE"
    )

    rows = [line.split("\t") for line in table.split("\n")]
    assert rows[0] == ["Datum", "Text", "Betrag"]
    assert rows[1] == ["01.01.1970", "TEST-Eingang", "CHF 0.01"]
    assert rows[-1] == ["", "Übertrag", "CHF 0.00"]


@pytest.mark.covers("FR-22")
def test_the_made_scan_needs_ocr() -> None:
    assert [(one.choice, one.text) for one in made("TEST-letter-scan.pdf")] == [
        (Choice.OCR, None)
    ] * 2


# --- Turn


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("stored", [0, 90, 180, 270])
@pytest.mark.parametrize(
    ("turn", "x", "y", "turned"),
    [
        ("1 0 0 1", 100, 700, 0),
        ("0 1 -1 0", 100, 100, 90),
        ("-1 0 0 -1", 500, 300, 180),
        ("0 -1 1 0", 100, 700, 270),
    ],
)
def test_the_text_says_how_far_the_page_is_turned(
    turn: str, x: float, y: float, turned: int, stored: int
) -> None:
    reading = read(pdf(text(x, y, LINE, turn=turn), f"/Rotate {stored}"))

    assert (reading.choice, reading.turned) == (Choice.TEXT_LAYER, turned)
    assert reading.text
    assert reading.text.text == LINE
    x0, y0, x1, y1 = reading.text.words[0][2:6]
    assert (x0 < x1 < 0.5, y0 < y1) == (True, True)
    # The words stand from left to right.
    assert reading.text.words[0][2] < reading.text.words[-1][2]


def test_a_page_without_text_has_the_turn_of_the_file() -> None:
    reading = read(pdf(PICTURE, "/Rotate 270"))

    assert (reading.choice, reading.turned) == (Choice.OCR, 270)


def test_the_places_belong_to_the_visible_part_of_the_page() -> None:
    data = pdf(text(100, 400, LINE), "/CropBox [100 200 500 600]")
    reading = read(data)

    assert reading.text
    assert reading.text.words[0][2] == 0
    assert 0.45 < reading.text.words[0][3] < reading.text.words[0][5] < 0.52


# --- Characters


@pytest.mark.covers("FR-22")
def test_a_hyphen_at_a_line_end_stays_and_the_line_ends() -> None:
    page = (
        text(50, 700, "This is one TEST line with a hyphen-")
        + text(50, 688, "ated word in it")
        + text(50, 500, LINE)
    )

    assert blocks(read(pdf(page)))[0] == (
        "TEXT",
        "This is one TEST line with a hyphen-\nated word in it",
    )


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(("hidden", "choice"), [(3, Choice.TEXT_LAYER), (4, Choice.OCR)])
def test_invisible_text(hidden: int, choice: Choice) -> None:
    """The line has 60 characters without white space, so 5% of all are 3.15."""
    line = "TEST" * 15
    page = text(50, 700, line) + b"BT 3 Tr /F 10 Tf 50 600 Td (" + b"9" * hidden + b") Tj ET"
    reading = read(pdf(page))

    assert reading.choice == choice
    assert "9" not in (reading.text.text if reading.text else "")


@pytest.mark.parametrize(
    ("size", "turn"), [(1.9, "1 0 0 1"), (10, ".19 0 0 .19"), (10, "0 .19 -.19 0")]
)
def test_the_size_is_the_one_on_the_page(size: float, turn: str) -> None:
    assert read(pdf(text(300, 400, LINE, size=size, turn=turn))).choice == Choice.OCR
    larger = turn.replace(".19", ".21")
    assert read(pdf(text(300, 400, LINE, size=size * 1.1, turn=larger))).choice == Choice.TEXT_LAYER


@pytest.mark.covers("FR-22")
def test_a_hidden_sign_does_not_join_two_numbers() -> None:
    page = text(50, 700, LINE) + b"BT /F 10 Tf 50 600 Td (100) Tj 3 Tr (|) Tj 0 Tr (200) Tj ET"

    assert blocks(read(pdf(page)))[1] == ("TEXT", "100 200")


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("turn", "x", "y"),
    [
        ("1 0 0 1", 100, 700),
        ("0 1 -1 0", 200, 100),
        ("-1 0 0 -1", 500, 300),
        ("0 -1 1 0", 200, 700),
    ],
)
def test_the_sign_of_a_note_is_no_digit_of_an_amount(turn: str, x: int, y: int) -> None:
    # The last one is what a browser makes.
    for size, rise in ((6, 4), (6, -1.5), (8.33, 3.33)):
        behind = f"(100) Tj /F {size} Tf {rise} Ts (2) Tj"
        before = f"/F {size} Tf {rise} Ts (2) Tj /F 10 Tf 0 Ts (100) Tj"
        for signs, result in ((behind, "100 2"), (before, "2 100")):
            page = (
                text(x, y, LINE, turn=turn) + f"BT /F 10 Tf {turn} 300 400 Tm {signs} ET".encode()
            )

            assert result in [words for _, words in blocks(read(pdf(page)))]


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("font", ["Times-Roman", "Times-Italic", "Helvetica-Oblique"])
@pytest.mark.parametrize("as_words", [False, True])
def test_a_letter_that_is_wider_than_its_place(font: str, as_words: bool) -> None:
    """The ink of an "f" goes into the space behind it, and in italics into the next letter."""
    objects = {3: f"<< /Type /Font /Subtype /Type1 /BaseFont /{font} >>".encode()}
    line = "(Kauf ) Tj (100) Tj" if as_words else "(Offerte Kauf 100) Tj"
    found = blocks(
        read(pdf(text(50, 700, LINE) + f"BT /F 10 Tf 50 100 Td {line} ET".encode(), "", objects))
    )

    assert found[-1] == ("TEXT", "Kauf 100" if as_words else "Offerte Kauf 100")


COURIER = {
    3: b"<< /Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding >>",
}


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("stored", [0, 180, 270])
@pytest.mark.parametrize(
    ("turn", "x", "y"),
    [("1 0 0 1", 0, 0), ("0 1 -1 0", 595, 0), ("-1 0 0 -1", 595, 842), ("0 -1 1 0", 0, 842)],
)
def test_a_table_with_a_text_for_each_letter(turn: str, x: int, y: int, stored: int) -> None:
    a, b, c, d = map(int, turn.split())
    table = [["TEST-row", f"{at}'234.5{at}", f"0.0{at}"] for at in range(8)]
    page = b"".join(
        letters(x + a * right + c * up, y + b * right + d * up, words, turn)
        for up, row in zip(range(500, 380, -14), table, strict=False)
        for right, words in zip((50, 250, 400), row, strict=True)
    )
    reading = read(pdf(page, f"/Rotate {stored}", COURIER))

    assert blocks(reading) == [("TABLE", "\n".join("\t".join(row) for row in table))]


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(("font", "gap"), [("Courier", 6), ("Courier", 5), ("Helvetica", 5)])
def test_a_quantity_and_a_price_with_their_unit(font: str, gap: float) -> None:
    """In Courier the gap is one letter wide, so nobody can say that these are two numbers."""
    objects = {3: f"<< /Type /Font /Subtype /Type1 /BaseFont /{font} >>".encode()}
    width = 6 if font == "Courier" else 5.56
    rows = b"".join(
        text(50, 700 - 14 * at, "TEST-item")
        + text(200, 700 - 14 * at, "1")
        + text(200 + width + gap, 700 - 14 * at, "100.00 CHF")
        for at in range(5)
    )
    reading = read(pdf(rows, "", objects))

    if gap == 6:
        assert (reading.choice, bool(reading.doubt)) == (Choice.OCR, True)
    else:
        first = blocks(reading)[0][1].split("\n")[0]
        assert first.split("\t")[1:] == ["1", "100.00 CHF"]


@pytest.mark.parametrize("small", [5, 8, 9.9])
def test_small_decimals_on_the_same_line_belong_to_the_amount(small: float) -> None:
    page = text(50, 700, LINE) + f"BT /F 10 Tf 50 600 Td (0.) Tj /F {small} Tf (01) Tj ET".encode()

    assert blocks(read(pdf(page)))[1] == ("TEXT", "0.01")


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("size", [8, 10, 14])
def test_a_sign_beside_a_label_stays_in_its_row(size: int) -> None:
    rows = b"".join(
        text(50, 700 - 14 * at, "TEST-label")
        + text(105, 703.4 - 14 * at, "2", size=6)
        + text(300, 700 - 14 * at, f"0.0{at}", size=size)
        for at in range(5)
    )

    assert blocks(read(pdf(rows))) == [
        ("TABLE", "\n".join(f"TEST-label 2\t0.0{at}" for at in range(5)))
    ]


@pytest.mark.covers("FR-22")
def test_a_font_with_bad_heights_keeps_the_rows() -> None:
    """Its letters go 15 points up and 9 down, but the lines are only 12 points apart."""
    font = (
        b"<< /Type /Font /Subtype /TrueType /BaseFont /TEST /Encoding /WinAnsiEncoding /FontDescriptor"
        b" << /Type /FontDescriptor /FontName /TEST /Flags 32 /FontBBox [0 -900 1000 1500]"
        b" /Ascent 1500 /Descent -900 /CapHeight 700 /ItalicAngle 0 /StemV 80 >> >>"
    )
    rows = b"".join(
        text(x, 700 - 12 * at, words)
        for at in range(4)
        for x, words in ((50, f"TEST-row-{at}"), (300, f"0.0{at}"))
    )
    reading = read(pdf(rows, "", {3: font}))

    assert blocks(reading) == [("TABLE", "\n".join(f"TEST-row-{at}\t0.0{at}" for at in range(4)))]


def test_a_size_below_zero_turns_the_text() -> None:
    reading = read(pdf(text(100, 700, LINE, size=-10, turn="-1 0 0 -1")))

    assert (reading.choice, reading.turned) == (Choice.TEXT_LAYER, 0)


@pytest.mark.covers("FR-22")
def test_a_page_that_is_not_straight_needs_ocr() -> None:
    """With 2 degrees, the end of a line is as high as the begin of the next one."""
    assert read(pdf(text(50, 600, LINE, turn=".9994 .0349 -.0349 .9994"))).choice == Choice.OCR


# --- Pictures, form fields and notes


@pytest.mark.covers("FR-22")
def test_a_picture_in_a_form_in_a_form_has_its_place() -> None:
    objects = {
        OWN: form(b"/X11 Do", 11, "1 0 0 1 10 20"),
        11: form(b"q 100 0 0 50 0 0 cm /X6 Do Q", 6),
    }
    page = text(50, 700, LINE) + b"q 2 0 0 2 100 200 cm /X10 Do Q"
    reading = read(pdf(page, "", objects, (OWN,)))

    assert reading.text
    assert reading.text.blocks[-1]["kind"] == "PICTURE"
    # From 120 to 320 of 595 points, and from 240 to 340 of 842 points above the lower edge.
    assert reading.text.blocks[-1]["box"] == [0.2017, 0.5962, 0.5378, 0.715]


def test_a_large_picture_with_little_text_needs_ocr() -> None:
    large = b"q 595 0 0 430 0 0 cm /X6 Do Q "

    assert read(pdf(large + text(50, 700, LINE))).choice == Choice.OCR
    assert read(pdf(large + b"".join(text(50, 700 - 12 * at, LINE) for at in range(6)))).text


NOTES = [
    ("Widget", "", Choice.OCR),
    ("FreeText", "", Choice.OCR),
    ("Stamp", "", Choice.OCR),
    ("Highlight", "", Choice.OCR),
    ("Popup", "", Choice.TEXT_LAYER),
    ("Link", "", Choice.TEXT_LAYER),
    ("Widget", "/F 2", Choice.TEXT_LAYER),
    ("Widget", "/F 32", Choice.TEXT_LAYER),
]


def note(kind: str, more: str, place: str = "50 600 250 620") -> dict[int, bytes]:
    return {OWN: f"<< /Type /Annot /Subtype /{kind} /FT /Tx /Rect [{place}] {more} >>".encode()}


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(("kind", "more", "choice"), NOTES)
def test_the_text_of_a_field_or_a_note_is_not_in_the_layer(
    kind: str, more: str, choice: Choice
) -> None:
    assert read(pdf(text(50, 700, LINE), "/Annots [10 0 R]", note(kind, more))).choice == choice


def test_a_link_with_a_picture_of_its_own_is_a_note() -> None:
    link = b"<< /Type /Annot /Subtype /Link /Rect [50 600 250 620] /AP << /N 11 0 R >> >>"
    data = pdf(text(50, 700, LINE), "/Annots [10 0 R]", {OWN: link, 11: form(b"0 0 9 9 re f", 6)})

    assert read(data).choice == Choice.OCR


def test_a_signature_without_a_picture_shows_nothing() -> None:
    data = pdf(text(50, 700, LINE), "/Annots [10 0 R]", note("Widget", "", "0 0 0 0"))

    assert read(data).choice == Choice.TEXT_LAYER


# --- Blank and bad pages


@pytest.mark.covers("FR-22")
def test_a_blank_page_has_an_empty_text() -> None:
    reading = read(pdf(b""))

    assert reading.choice == Choice.BLANK
    assert reading.text
    assert (reading.text.text, reading.text.words, reading.text.blocks) == ("", [], [])


@pytest.mark.parametrize("kind", ["Widget", "Ink"])
def test_a_page_with_only_a_note_is_not_blank(kind: str) -> None:
    assert read(pdf(b"", "/Annots [10 0 R]", note(kind, ""))).choice == Choice.OCR


def test_a_page_that_is_not_there() -> None:
    document = PdfDocument(pdf(b""))
    try:
        with pytest.raises(PdfiumError):
            read_page(document, 1)
    finally:
        document.close()


def test_the_library_runs_no_script() -> None:
    """The flags name V8 when the library has it."""
    assert not pypdfium2.PDFIUM_INFO.flags


def test_nothing_of_the_page_is_in_the_name_of_a_reading() -> None:
    reading = read(pdf(text(50, 700, "CANARY-line " * 6)))

    assert reading.text
    assert "CANARY-" in reading.text.text
    assert "CANARY-" not in repr(reading)


def test_only_the_worker_imports_the_reader() -> None:
    """The main process never parses a file (part 04, section 20.2)."""
    users = [
        path.name
        for path in Path(ROOT, "docproc", "docproc").glob("*.py")
        if any(
            name in path.read_text("utf-8") for name in ("pypdfium2", "from PIL", "pdf_page import")
        )
    ]

    assert sorted(users) == [
        "grey_box.py",
        "image_worker.py",
        "load_sheet.py",
        "lost_parts.py",
        "page_worker.py",
        "pdf_page.py",
        "scan_worker.py",
    ]
