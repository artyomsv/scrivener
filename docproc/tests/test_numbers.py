"""T-DOC-17: no number of a page changes, and none comes into another line. Else the page needs OCR."""

import time

import pytest
from pypdfium2 import PdfDocument

from docproc.pdf_page import Reading, read_page
from tests.number_pages import LINE, Row, odd_page, page, wide_page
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


def check(text: str, rows: list[Row], seed: int) -> None:
    """Each number is in its line, and there is no other one."""
    lines = text.split("\n")
    assert sorted(numbers(text)) == sorted(one for row in rows for one in row.numbers), seed
    for row in rows:
        (found,) = [numbers(line) for line in lines if row.label in line.split()]
        assert found == row.numbers, seed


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
        check(last(reading), rows, seed)
    # The rule is worth nothing when each page goes to OCR.
    assert kept > PART / 10


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("kind", ["cents", "boxes", "side", "layers"])
def test_odd_pages_of_chance(kind: str) -> None:
    kept = 0
    for seed in range(100):
        data, rows = odd_page(kind, seed)
        reading = read(data)
        if reading.text:
            kept += 1
            check(last(reading), rows, seed)
        else:
            assert reading.doubt, seed
    # Straight lines at the side can be read. The others never can.
    assert (kept > 25) == (kind == "side")


@pytest.mark.covers("FR-22")
def test_wide_rows() -> None:
    data, rows = wide_page(2000)
    begin = time.monotonic()
    reading = read(data)

    assert time.monotonic() - begin < 8
    assert reading.text
    check(reading.text.text, rows, 0)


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


@pytest.mark.covers("FR-22")
def test_raised_cents_are_a_doubt_but_the_sign_of_a_note_is_not() -> None:
    number, end = text(50, 600, "100"), 50 + 16.68

    assert beside(number, text(end, 603.5, "50", size=6)).doubt
    assert beside(text(end, 603.5, "50", size=6), number).doubt
    assert beside(number, text(end, 603.5, ".50", size=6)).doubt
    assert last(beside(number, text(end, 603.5, "2", size=6))) == "100 2"
    # Behind a point, one digit can be a part of the number.
    assert beside(text(50, 600, "0."), text(58.34, 603.5, "5", size=6)).doubt


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("step", [8.5, 14, 20, 40])
def test_one_digit_in_each_box_is_a_doubt(step: float) -> None:
    signs = [text(50 + step * at, 600, sign) for at, sign in enumerate("1234.50")]

    assert beside(*signs).doubt


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("signs", "gap", "is_doubt"),
    [
        (["1", "2"], 29, True),
        (["1", "2"], 31, False),  # below 3 sizes nobody knows if it is one number
        (["-", "1", "2"], 16.4, True),
        (["1", "2", "50"], 16.4, True),
        (["1", "/", "3"], 5, False),  # a page number
        (["TEST", "1", "/", "3"], 5, True),
        (["-", "5"], 5, False),  # a minus can stand apart
        (["1", "\u00b4", "50"], 16.4, True),
    ],
)
def test_two_digits_that_stand_alone(signs: list[str], gap: float, is_doubt: bool) -> None:
    widths = {"-": 3.33, "/": 2.78, "\u00b4": 3.33, "50": 11.12, "TEST": 26.12}
    x, parts = 50.0, []
    for sign in signs:
        parts.append(text(x, 600, sign))
        x += widths.get(sign, 5.56) + gap
    reading = beside(*parts)

    assert bool(reading.doubt) == is_doubt
    assert last(reading).split() == ([] if is_doubt else signs)


def test_a_point_that_stands_alone_in_a_number_is_a_doubt() -> None:
    assert beside(*(text(x, 600, sign) for x, sign in ((50, "12"), (80, "."), (100, "50")))).doubt


@pytest.mark.covers("FR-22")
def test_numbers_at_the_side_pass_the_same_checks() -> None:
    up = "0 1 -1 0"
    behind, before = text(300, 200, "450", turn=up), text(300, 200 - 16.68, "123", turn=up)

    # Nobody sees that these are two numbers, in whatever order the file has them.
    assert last(beside(behind, before)) == last(beside(before, behind)) == "123450"
    layers = (text(300, 200, words, turn=up) for words in ("123.00", "450.00"))
    assert beside(*layers).doubt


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
