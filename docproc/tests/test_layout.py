"""T-DOC-17: finds the turn of a page and makes its blocks from the places of the characters."""

import math
from collections.abc import Sequence

import pytest

from docproc import layout
from docproc.layout import blocks_of
from docproc.page_text import Doubt, build
from docproc.places import Box, Sheet, quarter
from docproc.text_layer import Character, Layer
from docproc.turn import turn_of

SHEET = Sheet(0, 0, 500, 1000)
RUNNING = "running text of the TEST pages"  # 30 characters


def line(x: float, top: float, words: str, size: float = 10, angle: float = 0) -> list[Character]:
    """Each character is half as wide as high. "top" counts from the upper edge."""
    y = SHEET.top - top
    return [
        Character(
            ord(one), (x + at * size / 2, y - size, x + (at + 1) * size / 2, y), size, angle=angle
        )
        for at, one in enumerate(words)
    ] + [Character(ord("\n"), (0, 0, 0, 0), 0)]


def upwards(x: float, top: float, words: str) -> list[Character]:
    """A line that goes up on the page, as beside a form."""
    y = SHEET.top - top
    return [
        Character(ord(one), (x, y + 5 * at, x + 10, y + 5 * at + 5), 10, angle=90)
        for at, one in enumerate(words)
    ] + [Character(ord("\n"), (0, 0, 0, 0), 0)]


def found(*lines: list[Character], pictures: tuple[Box, ...] = ()) -> list[tuple[str, str]]:
    layer = Layer(SHEET, [one for part in lines for one in part], pictures)
    page = build(blocks_of(layer))
    return [
        (one["kind"], page.text[one["start"] : one["start"] + one["length"]]) for one in page.blocks
    ]


# --- Turn


@pytest.mark.parametrize(
    ("angle", "turned"),
    [
        (0, 0),
        (0.1, 0),
        (-0.1, 0),
        (0.11, None),
        (45, None),
        (89.95, 90),
        (90, 90),
        (180, 180),
        (-180, 180),
        (-90, 270),
        (359.95, 0),
        (math.nan, None),
        (math.inf, None),
    ],
)
def test_the_nearest_full_turn(angle: float, turned: int | None) -> None:
    assert quarter(angle) == turned


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("upright", "turned", "stored", "result"),
    [
        (0, 49, 0, 0),  # too few characters say nothing
        (0, 49, 270, 270),
        (0, 50, 0, 90),
        (30, 40, 0, 90),
        (40, 30, 90, 0),
        (40, 40, 0, 0),  # the same number: the turn of the file
        (40, 40, 90, 90),
        (40, 40, 180, 0),
    ],
)
def test_the_most_characters_say_the_turn(
    upright: int, turned: int, stored: int, result: int
) -> None:
    characters = line(9, 9, "A" * upright) + line(9, 9, "A" * turned, angle=90)

    assert turn_of(characters, Sheet(0, 0, 500, 1000, stored)) == result


def test_hidden_text_and_white_space_say_no_turn() -> None:
    hidden = [Character(65, (9, 9, 10, 10), 10, drawn=False, angle=90)] * 99
    spaces = [Character(32, (9, 9, 10, 10), 10, angle=90)] * 99

    assert turn_of(line(9, 9, "A" * 50) + hidden + spaces, SHEET) == 0


# --- Lines and paragraphs


@pytest.mark.covers("FR-22")
def test_the_order_on_the_page_counts_and_not_the_order_in_the_file() -> None:
    assert found(line(50, 300, "third"), line(50, 100, "first"), line(50, 200, "second")) == [
        ("TEXT", "first"),
        ("TEXT", "second"),
        ("TEXT", "third"),
    ]


@pytest.mark.parametrize(
    ("top", "text"), [(117, "one\ntwo"), (117.1, "one\n\ntwo"), (108, "one\ntwo")]
)
def test_a_paragraph_ends_at_a_gap(top: float, text: str) -> None:
    blocks = found(line(50, 100, "one"), line(50, top, "two"))

    assert "\n\n".join(words for _, words in blocks) == text


def test_another_size_begins_a_new_block() -> None:
    assert len(found(line(50, 100, "one"), line(50, 112, "two", 11.5))) == 1
    assert len(found(line(50, 100, "one"), line(50, 112, "two", 11.6))) == 2


@pytest.mark.parametrize(("x", "count"), [(72, 1), (72.1, 2)])
def test_words_with_a_wide_gap_are_two_cells(x: float, count: int) -> None:
    """The first word ends at 65. A gap of 0.7 of the height is one of 7."""
    rows = [line(50, top, "one") + line(x, top, "two") for top in (100, 112)]
    ((kind, text),) = found(*rows)

    assert (kind, len(text.split("\n")[0].split("\t"))) == (
        "TABLE" if count == 2 else "TEXT",
        count,
    )


@pytest.mark.covers("FR-22")
def test_letters_in_any_order_in_the_file_are_one_word() -> None:
    letters = [one for at, sign in enumerate("1'234.50") for one in line(300 + 5 * at, 100, sign)]

    assert found(letters[::-1], line(50, 100, "Sum")) == [("TEXT", "Sum 1'234.50")]


# --- Names of blocks


@pytest.mark.covers("FR-22")
def test_title_header_and_footer() -> None:
    body = [line(50, 500 + 12 * at, RUNNING) for at in range(5)]

    assert [kind for kind, _ in found(*body, line(50, 300, "Title", 12))] == ["TITLE", "TEXT"]
    assert [kind for kind, _ in found(*body, line(50, 300, "Text", 11.9))] == ["TEXT", "TEXT"]
    assert [kind for kind, _ in found(*body, line(50, 50, "above"))] == ["HEADER", "TEXT"]
    assert [kind for kind, _ in found(*body, line(50, 50.1, "above"))] == ["TEXT", "TEXT"]
    assert [kind for kind, _ in found(*body, line(50, 940, "below"))] == ["TEXT", "FOOTER"]
    assert [kind for kind, _ in found(*body, line(50, 939.9, "below"))] == ["TEXT", "TEXT"]


@pytest.mark.parametrize(
    ("lines", "kind"),
    [
        (["1. one", "2. two"], "LIST"),
        (["a) one", "b) two"], "LIST"),
        (["- one", "goes on", "- two"], "LIST"),
        (["• one"], "LIST"),
        (["1. Heading"], "TEXT"),
        (["01.01.1970 one", "01.01.1970 two"], "TEXT"),
        (["-0.01 one", "-0.01 two"], "TEXT"),
    ],
)
def test_a_list_has_signs_or_numbers(lines: list[str], kind: str) -> None:
    rows = [line(50, 100 + 12 * at, words) for at, words in enumerate(lines)]

    assert found(*rows) == [(kind, "\n".join(lines))]


# --- Tables


def table(*rows: Sequence[tuple[float, str]]) -> list[list[Character]]:
    return [
        [one for x, words in row for one in line(x, 100 + 20 * at, words)]
        for at, row in enumerate(rows)
    ]


@pytest.mark.covers("FR-22")
def test_an_empty_cell_keeps_its_tab() -> None:
    rows = table(
        [(50, "Date"), (200, "Out"), (300, "In")],
        [(50, "1"), (200, "0.01")],
        [(50, "2"), (300, "0.01")],
    )

    assert found(*rows) == [("TABLE", "Date\tOut\tIn\n1\t0.01\t\n2\t\t0.01")]


def test_money_out_and_money_in_stay_two_columns_without_a_heading() -> None:
    rows = table([(50, "1"), (200, "0.01")], [(50, "2"), (300, "0.01")], [(50, "3"), (200, "0.01")])

    assert found(*rows) == [("TABLE", "1\t0.01\t\n2\t\t0.01\n3\t0.01\t")]


def test_a_heading_on_the_left_of_its_numbers_never_moves_a_number() -> None:
    rows = table(
        [(50, "Text"), (300, "Sum")], [(50, "a"), (330, "0.01")], [(50, "b"), (330, "0.00")]
    )

    assert found(*rows) == [("TABLE", "Text\tSum\t\na\t\t0.01\nb\t\t0.00")]


@pytest.mark.covers("FR-22")
def test_a_short_word_between_two_columns_does_not_join_them() -> None:
    """The heading touches both columns, but no amount of one touches an amount of the other."""
    rows = table(
        [(50, "Text"), (268, "CHF.")],
        [(50, "a"), (222, "0000000.01")],
        [(50, "b"), (286, "0000000.02")],
        [(50, "c"), (222, "0000000.03")],
        [(50, "d"), (286, "0000000.04")],
    )
    ((_, text),) = found(*rows)

    cells = [row.split("\t") for row in text.split("\n")]
    assert [row.index(f"0000000.0{at}") for at, row in enumerate(cells) if at] == [1, 2, 1, 2]


@pytest.mark.parametrize(("gap", "cells"), [(3.1, 1), (3.3, 2)])
def test_two_amounts_with_a_small_gap_are_two_cells(gap: float, cells: int) -> None:
    rows = table(*[[(50, "a"), (200, "0.01"), (220 + gap, "0.02")]] * 2)
    ((_, text),) = found(*rows)

    assert len(text.split("\n")[0].split("\t")) == cells + 1


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("amount", ["1 000.00", "-1 000.00", "(1 000.00)"])
def test_an_amount_with_a_space_is_one_cell(amount: str) -> None:
    """In a font with a fixed width, the space is as wide as a digit."""
    rows = table(*[[(50, "a"), (200, amount), (300, "0.01")]] * 2)
    ((_, text),) = found(*rows)

    assert text.split("\n")[0] == f"a\t{amount}\t0.01"

    first, second = amount.split()
    # Two texts at the same places: a quantity and a price look the same.
    with pytest.raises(Doubt):
        found(*table(*[[(50, "a"), (200, first), (205 + 5 * len(first), second)]] * 2))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("gap", [4, 4.6, 5.4, 6])
def test_a_quantity_beside_a_price_is_a_cell_of_its_own(gap: float) -> None:
    rows = table(*[[(50, "a"), (200, "1"), (205 + gap, "000.01")]] * 2)
    ((_, text),) = found(*rows)

    assert text.split("\n")[0] == "a\t1\t000.01"


def test_a_small_line_under_a_large_amount_is_another_line() -> None:
    assert found(line(50, 100, "0.01", 18), line(50, 119, "0.02", 6)) == [
        ("TITLE", "0.01"),
        ("TEXT", "0.02"),
    ]


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("size", [8, 10, 20])
def test_a_raised_sign_or_a_large_amount_stays_on_its_line(size: float) -> None:
    """All stand on one line, only the sign of a note is 3.4 points higher."""

    def on(x: float, base: float, words: str, high: float) -> list[Character]:
        return line(x, base - high * 0.8, words, high)

    rows = [
        on(50, base, "TEST-fee", 10)
        + on(94, base - 3.4, "1", 6)
        + on(300, base - 0.02, f"0.0{at}", size)
        for at, base in enumerate((100, 122))
    ]
    ((kind, text),) = found(*rows)

    assert (kind, text) == ("TABLE", "TEST-fee 1\t0.00\nTEST-fee 1\t0.01")


def test_a_second_line_of_a_cell_stays_in_the_table() -> None:
    rows = table(
        [(50, "a"), (300, "0.01")], [(50, "more")], [(50, "b"), (300, "0.00")], [(50, "end")]
    )

    assert found(*rows) == [("TABLE", "a\t0.01\nmore\t\nb\t0.00"), ("TEXT", "end")]


def test_a_cell_over_two_columns_keeps_the_order_of_the_words() -> None:
    rows = table(
        [(50, "a"), (200, "b"), (300, "c")],
        [(50, "wide " * 12), (400, "d")],
        [(50, "a"), (200, "b"), (300, "c")],
    )
    ((kind, text),) = found(*rows)

    assert kind == "TABLE"
    assert text.split("\n")[1].replace("\t", " ").split() == ["wide"] * 12 + ["d"]


def test_one_line_with_a_gap_is_no_table() -> None:
    assert found(line(50, 100, "Place") + line(300, 100, "Date")) == [("TEXT", "Place Date")]


def test_a_line_with_too_many_cells_is_no_table() -> None:
    def rows(columns: int) -> list[list[Character]]:
        return [
            [one for at in range(columns) for one in line(5 + 12 * at, top, "10", 4)]
            for top in (100, 105)
        ]

    assert [kind for kind, _ in found(*rows(layout.MAX_COLUMNS))] == ["TABLE"]
    assert [kind for kind, _ in found(*rows(layout.MAX_COLUMNS + 1))] == ["TEXT"]


# --- Columns of running text


@pytest.mark.covers("FR-22")
def test_two_columns_of_running_text_are_read_one_after_the_other() -> None:
    title = line(50, 100, "A heading over both of the two columns of this page")
    left = [line(50, 130 + 12 * at, f"{RUNNING} L") for at in range(3)]
    right = [line(280, 134 + 12 * at, f"{RUNNING} R") for at in range(3)]
    end = line(50, 200, "A last line over both of the two columns of this page")

    texts = [text for _, text in found(title, *right, *left, end)]
    assert [text[-1] for text in texts] == ["e", "L", "R", "e"]
    assert [text.count("\n") for text in texts] == [0, 2, 2, 0]


@pytest.mark.parametrize("words", [RUNNING, RUNNING[1:]])
def test_two_columns_need_three_lines_of_running_text(words: str) -> None:
    def kinds(count: int) -> list[str]:
        left = [line(50, 130 + 12 * at, words) for at in range(count)]
        right = [line(280, 130 + 12 * at, words) for at in range(count)]
        return [kind for kind, _ in found(*left, *right)]

    long = len(words) == len(RUNNING)
    assert kinds(3) == (["TEXT", "TEXT"] if long else ["TABLE"])
    assert kinds(2) == ["TABLE"]


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("words", ["TEST-total", "TEST-total of all the positions above"])
@pytest.mark.parametrize("number", ["0.01", "CHF 0.01"])
def test_a_total_below_two_columns_stays_with_its_number(words: str, number: str) -> None:
    left = [line(50, 130 + 12 * at, RUNNING) for at in range(4)]
    right = [line(280, 130 + 12 * at, RUNNING) for at in range(4)]
    total = line(50, 178, words) + line(400, 178, number)

    assert [text for _, text in found(*left, *right, total)][-1] == f"{words} {number}"


# --- Other directions and pictures


@pytest.mark.covers("FR-22")
def test_text_in_another_direction_comes_last() -> None:
    across = line(10, 90, "COPY", angle=45)
    aside = upwards(5, 80, "form 0")

    assert found(across, aside, line(50, 100, "one"), line(50, 112, "two")) == [
        ("TEXT", "one\ntwo"),
        ("TEXT", "COPY"),
        ("TEXT", "form 0"),
    ]


def test_a_word_ends_where_the_direction_changes() -> None:
    first, second = line(50, 100, "one")[:-1], line(68, 100, "two")
    assert found(first, upwards(200, 500, "aside")[:-1], second) == [
        ("TEXT", "one two"),
        ("TEXT", "aside"),
    ]


@pytest.mark.covers("FR-22")
def test_a_picture_comes_before_the_text_below_its_upper_edge() -> None:
    picture: Box = (100, 700, 200, 800)  # from 200 to 300 points under the upper edge

    assert found(line(50, 100, "one"), line(50, 200, "two"), pictures=(picture,)) == [
        ("TEXT", "one"),
        ("PICTURE", ""),
        ("TEXT", "two"),
    ]


def test_small_pictures_and_pictures_without_a_place_are_left_out() -> None:
    """One percent of the page has 5,000 square points."""
    assert found(pictures=((0, 0, 50, 99), (0, 0, math.nan, 99), (0, 0, math.inf, 99))) == []
    assert found(pictures=((0, 0, 50, 100),)) == [("PICTURE", "")]
    assert len(found(pictures=((0, 0, 99, 99),) * 101)) == layout.MAX_PICTURES
