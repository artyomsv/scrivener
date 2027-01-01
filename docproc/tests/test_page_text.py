"""T-DOC-16: places on an upright page, the characters of a text, and its words and blocks."""

import math
import unicodedata
from dataclasses import replace

import pytest

from docproc import page_text
from docproc.contract import Contract
from docproc.page_text import (
    Block,
    Doubt,
    Line,
    PageText,
    TooMuchText,
    Word,
    build,
    clean,
    lines_of,
)
from docproc.places import Box, Sheet, around, turned_place
from docproc.text_layer import Character

BOX: Box = (0.1, 0.2, 0.3, 0.4)
# The page of a PDF does not have to begin at 0.
SHEET = Sheet(100, 1000, 300, 1400)


# --- Places


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("turned", "place"),
    [
        (0, (0.1, 0.2, 0.25, 0.4)),
        (90, (0.6, 0.1, 0.8, 0.25)),
        (180, (0.75, 0.6, 0.9, 0.8)),
        (270, (0.2, 0.75, 0.4, 0.9)),
    ],
)
def test_a_place_on_the_upright_page(turned: int, place: Box) -> None:
    sheet = Sheet(100, 1000, 300, 1400, turned)

    # From the left 20 of 200 points, from the top 80 of 400 points.
    assert sheet.place((120, 1240, 150, 1320)) == place


@pytest.mark.parametrize("turned", [0, 90, 180, 270])
@pytest.mark.parametrize("other", [0, 90, 180, 270])
def test_a_place_can_be_turned_later(turned: int, other: int) -> None:
    box = (120, 1240, 150, 1320)
    first = Sheet(100, 1000, 300, 1400, turned).place(box)

    assert turned_place(first, (other - turned) % 360) == (
        Sheet(100, 1000, 300, 1400, other).place(box)
    )


def test_a_place_has_four_decimals_and_stays_on_the_page() -> None:
    sheet = Sheet(0, 0, 3, 3)

    assert sheet.place((1, 1, 2, 2)) == (0.3333, 0.3333, 0.6667, 0.6667)
    assert sheet.place((-1, -1e308, 1e308, 4)) == (0, 0, 1, 1)
    assert "-" not in str(sheet.place((-1e-9, 3, -1e-9, 3 + 1e-9)))


@pytest.mark.parametrize("wrong", [math.nan, math.inf])
def test_a_place_without_a_number_is_refused(wrong: float) -> None:
    with pytest.raises(ValueError, match="four numbers"):
        SHEET.place((wrong, 0, 1, 1))


@pytest.mark.parametrize(
    "edges", [(0, 0, 0, 1), (0, 1, 1, 0), (0, 0, math.nan, 1), (0, 0, 1, math.inf)]
)
def test_a_page_without_a_size_is_refused(edges: Box) -> None:
    with pytest.raises(ValueError, match="width and a height"):
        Sheet(*edges)


def test_another_turn_is_refused() -> None:
    with pytest.raises(ValueError, match="turned"):
        Sheet(0, 0, 1, 1, 45)


def test_the_box_around_boxes() -> None:
    assert around([(2, 3, 4, 5), (1, 4, 3, 6)]) == (1, 3, 4, 6)
    assert around([(10, 3, 5, 1), (15, 3, 10, 1)]) == (5, 1, 15, 3)


# --- Characters


@pytest.mark.parametrize(
    ("raw", "text"),
    [
        ("Mu\u0308ller", "Müller"),
        ("Mu\u00ad\u0308ller", "Müller"),
        ("Mu\u0000\u0308ller", "Müller"),
        ("a\tb\nc", "a\tb\nc"),
        ("a\r\u001f\u007f\u0085\u00adb", "ab"),
        ("\U0001f600", "\ufffd"),
        ("\ud83d", "\ufffd"),
        ("\U0002f800", "\u4e3d"),  # NFC has a character below U+FFFF for this one
        ("\uffff\u00a0€", "\uffff\u00a0€"),
    ],
)
def test_the_characters_of_a_text(raw: str, text: str) -> None:
    assert clean(raw) == text
    assert unicodedata.is_normalized("NFC", clean(raw))


# --- Words of a text layer


def written(text: str, at: int = 0, **changes: bool) -> list[Character]:
    """Each character is 5 points wide and 20 high, from the left edge at the top."""
    return [
        Character(ord(one), (100 + 5 * place, 1380, 105 + 5 * place, 1400), 10, **changes)
        for place, one in enumerate(text, at)
    ]


def texts(lines: list[Line]) -> list[list[str]]:
    return [[word.text for cell in line for word in cell] for line in lines]


def test_white_space_ends_a_word_and_a_line() -> None:
    lines = lines_of(written("TEST  Mu\u0308ller\u00a0CHF\r\n \n0.01"), SHEET)

    assert texts(lines) == [["TEST", "Müller", "CHF"], ["0.01"]]
    assert lines[0][0][0] == Word("TEST", (0, 0, 0.1, 0.05), 100)
    assert lines[0][0][1].box == (0.15, 0, 0.325, 0.05)


def test_hidden_characters_are_not_in_the_text() -> None:
    characters = written("TE") + written("CANARY", drawn=False) + written("ST", 2)

    assert texts(lines_of(characters, SHEET)) == [["TEST"]]


def added(text: str) -> list[Character]:
    return [Character(ord(one), (0, 0, 0, 0), 0, added=True) for one in text]


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("between", "x", "y", "size", "words"),
    [
        ("", 9.9, 0, 10, ["ab"]),  # wide lettering: up to the size of the text
        ("", 10.1, 0, 10, ["a", "b"]),
        ("new", 1.49, 0, 10, ["ab"]),  # with a hint up to 0.15 of it
        ("new", 1.51, 0, 10, ["a", "b"]),
        ("\r\n", 1.49, 0, 10, ["ab"]),
        ("\r\n", 1.51, 0, 10, ["a", "b"]),
        (" ", 0.49, 0, 10, ["ab"]),  # with a space up to 0.05 of it
        (" ", 0.51, 0, 10, ["a", "b"]),
        ("", -6.49, 0, 10, ["ab"]),  # 0.15 before the last letter begins
        ("", -6.51, 0, 10, ["a", "b"]),
        ("", 0, 0.99, 10, ["ab"]),
        ("", 0, 1.01, 10, ["a", "b"]),
        ("", 0, -1.01, 10, ["a", "b"]),
        ("", 0, 1.9, 20, ["ab"]),  # the larger of the two sizes counts
    ],
)
def test_a_gap_or_another_line_ends_a_word(
    between: str, x: float, y: float, size: float, words: list[str]
) -> None:
    first = Character(ord("a"), (100, 1380, 105, 1392), 10)
    box = (105 + x, 1380 + y, 110 + x, 1392 + y)
    second = Character(ord("b"), box, size, begins=between == "new")

    read = lines_of([first, *added(between.replace("new", "")), second], SHEET)

    # A line end that PDFium added counts only together with a gap.
    assert texts(read) == ([[one] for one in words] if between == "\r\n" else [words])


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("gap", "size", "begins", "found"),
    [
        (0.49, 10, True, ["12"]),
        (0.51, 10, True, None),  # above 0.05 of the size it can be two numbers
        (0.26, 5, True, None),  # of the smaller one
        (1.49, 10, True, None),
        (1.51, 10, True, ["1", "2"]),  # the line of the layout looks for the boxes of a form
        (0.51, 10, False, None),
        (-1.51, 10, True, None),
    ],
)
def test_a_number_with_two_readings_is_a_doubt(
    gap: float, size: float, begins: bool, found: list[str] | None
) -> None:
    first = Character(ord("1"), (100, 1380, 105, 1392), 10)
    second = Character(ord("2"), (105 + gap, 1380, 110 + gap, 1392), size, begins=begins)

    if found is None:
        with pytest.raises(Doubt):
            lines_of([first, second], SHEET)
    else:
        assert texts(lines_of([first, second], SHEET)) == [found]


def test_a_mark_on_its_letter_is_in_the_same_word() -> None:
    characters = written("Mu") + written("\u0308", 1) + written("ller", 2)

    assert texts(lines_of(characters, SHEET)) == [["M\u00fcller"]]


def test_a_slanted_text_has_only_white_space_to_go_by() -> None:
    one, other = (replace(sign, angle=45) for sign in written("ab"))

    assert texts(lines_of([one, *added("\r\n"), other], SHEET)) == [["a"], ["b"]]
    with pytest.raises(Doubt):
        lines_of([replace(written("1")[0], angle=45)], SHEET)


@pytest.mark.covers("FR-22")
def test_letters_with_one_place_are_one_word() -> None:
    """One sign of a font can stand for "ffi". Then its three letters have the same box."""
    characters = written("O") + [replace(written("f", 1)[0], code=ord(one)) for one in "ffi"]

    assert texts(lines_of(characters + written("zi", 2), SHEET)) == [["Offizi"]]


def test_a_character_without_a_known_value_is_seen() -> None:
    assert texts(lines_of(written("1") + written("7", 1, known=False), SHEET)) == [["1\ufffd"]]


def test_a_word_without_a_character_is_left_out() -> None:
    assert lines_of(written("\u00ad \u0002\n"), SHEET) == []


# --- Text, words and blocks


def line(*cells: str) -> Line:
    return [[Word(text, BOX) for text in cell.split(" ") if text] for cell in cells]


def assert_same_in_utf_16(page: PageText) -> list[str]:
    """Java and JavaScript cut the text by UTF-16 units."""
    units = page.text.encode("utf-16-le")
    cut = []
    for row in page.words:
        start, length = int(row[0]), int(row[1])
        word = page.text[start : start + length]
        assert units[2 * start : 2 * (start + length)].decode("utf-16-le") == word
        cut.append(word)
    return cut


def test_the_page_has_the_form_of_the_page_set(contract: Contract) -> None:
    page = build(
        [
            Block("TITLE", BOX, [line("TEST \U0001f600 Mu\u0308ller")]),
            Block("PICTURE", BOX),
            Block("TABLE", BOX, [line("Betrag", "", "0.01"), line("", "", ""), line("", "TEST")]),
            Block("TEXT", BOX, [line("")]),
            Block("TEXT", BOX, [line("one two"), line("three")]),
        ]
    )

    assert page.text == "TEST \ufffd Müller\n\nBetrag\t\t0.01\n\tTEST\n\none two\nthree"
    words = ["TEST", "\ufffd", "Müller", "Betrag", "0.01", "TEST", "one", "two", "three"]
    assert assert_same_in_utf_16(page) == words
    assert page.words[2] == [7, 6, 0.1, 0.2, 0.3, 0.4, 100]
    assert [(one["kind"], page.text[one["start"] :][: one["length"]]) for one in page.blocks] == [
        ("TITLE", "TEST \ufffd Müller"),
        ("PICTURE", ""),
        ("TABLE", "Betrag\t\t0.01\n\tTEST"),
        ("TEXT", "one two\nthree"),
    ]
    assert contract.faults("page-set.schema.json#/$defs/fromSandbox", page_set(page)) == set()


def page_set(page: PageText) -> dict[str, object]:
    image = {"output": 2, "type": "image/png", "width": 1, "height": 1, "bytes": 1}
    row = {
        "page": 1,
        "source": "TEXT_LAYER",
        "drawn": True,
        "unsure": False,
        "turned": 0,
        "text": page.text,
        "image": image | {"sha256": "0" * 64},
        "words": page.words,
        "blocks": page.blocks,
    }
    engine = {"name": "TEST", "version": "0", "languages": ["deu", "eng"]}
    return {"format": 1, "firstPage": 1, "lastPage": 1, "engine": engine, "pages": [row]}


def test_white_space_in_a_word_makes_no_cell_and_no_line() -> None:
    page = build([Block("TEXT", BOX, [[[Word(" CHF\t0.01\n", BOX, 97), Word("\n", BOX)]]])])

    assert page.text == "CHF 0.01"
    assert page.words == [[0, 8, 0.1, 0.2, 0.3, 0.4, 97]]


def test_a_page_without_blocks_is_empty() -> None:
    assert build([]) == PageText("", [], [])


def test_the_limits_of_a_page(monkeypatch: pytest.MonkeyPatch) -> None:
    assert (page_text.MAX_CHARACTERS, page_text.MAX_WORDS) == (200_000, 50_000)
    monkeypatch.setattr(page_text, "MAX_CHARACTERS", 9)
    monkeypatch.setattr(page_text, "MAX_WORDS", 2)

    assert build([Block("TEXT", BOX, [line("TEST 1234")])]).text == "TEST 1234"
    with pytest.raises(TooMuchText):
        build([Block("TEXT", BOX, [line("TEST 12345")])])
    with pytest.raises(TooMuchText):
        build([Block("TEXT", BOX, [line("a b c")])])
    hidden = written("CANARY", drawn=False)
    assert texts(lines_of(written("TEST 12345") + hidden, SHEET)) == [["TEST", "12345"]]
    with pytest.raises(TooMuchText):
        lines_of(written("TEST 123456"), SHEET)


def test_no_text_is_shown() -> None:
    page = build([Block("TEXT", BOX, [line("CANARY-text")])])

    assert "CANARY" not in repr(page) + repr(line("CANARY-text")) + repr(
        Block("TEXT", BOX, [line("CANARY")])
    )
