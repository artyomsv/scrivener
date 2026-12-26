"""T-DOC-17: no number of a page changes, and none comes into another line. Else the page needs OCR."""

import pytest
from pypdfium2 import PdfDocument

from docproc.pdf_page import Reading, read_page
from tests.number_pages import LINE, page
from tests.pdfs import pdf, text

PAGES, PART = 600, 50


def read(data: bytes) -> Reading:
    document = PdfDocument(data)
    try:
        return read_page(document, 0)
    finally:
        document.close()


def beside(*parts: bytes) -> Reading:
    return read(pdf(text(50, 780, LINE) + b"".join(parts)))


def last(reading: Reading) -> str:
    """The text below the long line, or nothing for a page that needs OCR."""
    return reading.text.text.split("\n\n", 1)[1] if reading.text else ""


def numbers(line: str) -> list[str]:
    return [word for word in line.split() if any(map(str.isdigit, word))]


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("begin", range(0, PAGES, PART))
def test_pages_of_chance(begin: int) -> None:
    """Gaps, sizes, rows and directions come by chance."""
    kept = 0
    for seed in range(begin, begin + PART):
        data, rows = page(seed)
        reading = read(data)
        if not reading.text:
            assert reading.doubt, seed
            continue
        kept += 1
        lines = last(reading).split("\n")
        assert sorted(numbers(" ".join(lines))) == sorted(
            number for row in rows for number in row.numbers
        ), seed
        for row in rows:
            ((*found,),) = [numbers(line) for line in lines if row.label in line.split()]
            assert found == row.numbers, seed
    # The rule is worth nothing when each page goes to OCR.
    assert kept > PART / 4


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("gap", "found"),
    [(0.6, ""), (1.4, ""), (1.6, "{} {}"), (2.0, "{} {}"), (2.6, "{} {}")],
)
@pytest.mark.parametrize(("first", "second"), [("1", "100.00"), ("100", "200")])
def test_two_numbers_with_a_small_gap(first: str, second: str, gap: float, found: str) -> None:
    """Below 0.15 of the size nobody can say if it is one number or two."""
    end = 50 + 5.56 * len(first)
    reading = beside(text(50, 600, first), text(end + gap, 600, second))

    assert last(reading) == found.format(first, second)
    assert bool(reading.doubt) == (not found)


@pytest.mark.parametrize("spacing", [0.5, 1.6, 2, 3])
def test_wide_lettering_inside_one_text_stays_whole(spacing: float) -> None:
    page = f"BT /F 10 Tf {spacing} Tc 50 600 Td (TEST 1'234.50) Tj ET".encode()

    assert last(beside(page)) == "TEST 1'234.50"


def test_one_wide_gap_inside_a_number_is_a_doubt() -> None:
    assert beside(b"BT /F 10 Tf 50 600 Td [(1) -100 (100.00)] TJ ET").doubt


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(("small", "large", "step"), [(8, 22, 9), (5, 14, 5.5)])
def test_two_rows_of_small_text_beside_a_large_amount(small: int, large: int, step: float) -> None:
    rows = [
        text(x, 600 - step * at, words, size=small)
        for at, row in enumerate((("TEST-a", "0.01"), ("TEST-b", "0.02")))
        for x, words in zip((50, 100), row, strict=True)
    ]
    reading = beside(*rows, text(300, 600 - step, "0.03", size=large))

    assert last(reading) == "TEST-a\t0.01\t\nTEST-b\t0.02\t0.03"


def test_a_large_amount_between_two_small_labels_is_a_doubt() -> None:
    labels = text(50, 600, "TEST-a", size=8), text(50, 591, "TEST-b", size=8)

    assert beside(*labels, text(300, 595.5, "0.03", size=22)).doubt


def test_a_number_that_is_not_straight_is_a_doubt() -> None:
    turn = ".7071 .7071 -.7071 .7071"

    assert last(beside(text(300, 300, "AB", turn=turn))) == "AB"
    assert beside(text(300, 300, "12", turn=turn)).doubt


def test_a_point_before_a_number() -> None:
    """A number that ends at its point goes on behind a gap. Points that lead to a number do not."""
    end = 50 + 26.93
    assert beside(text(50, 600, "1'234."), text(end + 1.8, 600, "50")).doubt

    end = 50 + 47.8
    assert last(beside(text(50, 600, "TEST........"), text(end + 1.8, 600, "50"))) == (
        "TEST........ 50"
    )
