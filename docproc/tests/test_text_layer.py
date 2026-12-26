"""T-DOC-16: the five tests of the text layer, each just inside its limit, at it and outside."""

import math
from collections.abc import Sequence

import pytest

from docproc.places import Box, Sheet
from docproc.text_layer import Character, Choice, Fault, Layer, choose, faults

SHEET = Sheet(0, 0, 100, 200)
INSIDE: Box = (10, 10, 12, 12)
NAN = math.nan


def good(count: int) -> list[Character]:
    return [Character(ord("A"), INSIDE, 10)] * count


def layer(characters: Sequence[Character], *pictures: Box, marks: int = 0) -> Layer:
    return Layer(SHEET, characters, pictures, marks)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(("count", "found"), [(49, {Fault.CHARACTERS}), (50, set()), (51, set())])
def test_the_number_of_characters(count: int, found: set[Fault]) -> None:
    page = layer(good(count))

    assert faults(page) == found
    assert choose(page) == (Choice.OCR if found else Choice.TEXT_LAYER)


def test_white_space_is_not_counted() -> None:
    spaces = [Character(ord(one), INSIDE, 0, drawn=False) for one in " \n\r\t\u00a0"] * 100

    assert faults(layer(good(49) + spaces)) == {Fault.CHARACTERS}
    assert faults(layer(good(50) + spaces)) == set()


@pytest.mark.parametrize(("unusual", "found"), [(4, set()), (5, set()), (6, {Fault.USUAL})])
def test_the_part_of_usual_characters(unusual: int, found: set[Fault]) -> None:
    strange = [Character(0x200E, INSIDE, 10)] * unusual

    assert faults(layer(good(100 - unusual) + strange)) == found


@pytest.mark.parametrize("sign", ["ü", "\u0308", "7", ",", "€", "漢", "\U0002f800"])
def test_a_usual_character(sign: str) -> None:
    assert faults(layer(good(50) + [Character(ord(sign), INSIDE, 10)] * 50)) == set()


@pytest.mark.parametrize(
    ("unknown", "count", "found"),
    [(1, 101, set()), (1, 100, set()), (1, 99, {Fault.UNKNOWN}), (2, 100, {Fault.UNKNOWN})],
)
def test_the_part_of_unknown_characters(unknown: int, count: int, found: set[Fault]) -> None:
    strange = [Character(ord("A"), INSIDE, 10, known=False)] * unknown

    assert faults(layer(good(count - unknown) + strange)) == found


@pytest.mark.parametrize(
    "code", [0, -1, 0xFFFD, 0xE000, 0xF8FF, 0xF0000, 0xD83D, 0x110000, 0x1D7CF, 0x1F600]
)
def test_a_value_that_nobody_knows(code: int) -> None:
    assert faults(layer(good(98) + [Character(code, INSIDE, 10)] * 2)) == {Fault.UNKNOWN}


HIDDEN = {
    "invisible": Character(ord("A"), INSIDE, 10, drawn=False),
    "left": Character(ord("A"), (-3, 10, -1, 12), 10),
    "right": Character(ord("A"), (101, 10, 103, 12), 10),
    "below": Character(ord("A"), (10, -3, 12, -1), 10),
    "above": Character(ord("A"), (10, 201, 12, 203), 10),
    "small": Character(ord("A"), INSIDE, 1.99),
    "no size": Character(ord("A"), INSIDE, NAN),
    "endless size": Character(ord("A"), INSIDE, math.inf),
    "no place": Character(ord("A"), (NAN, 10, 12, 12), 10),
    "two reasons": Character(ord("A"), INSIDE, 1, drawn=False),
}


@pytest.mark.parametrize("reason", HIDDEN)
@pytest.mark.parametrize(("hidden", "found"), [(4, set()), (5, set()), (6, {Fault.HIDDEN})])
def test_the_part_of_hidden_text(reason: str, hidden: int, found: set[Fault]) -> None:
    assert faults(layer(good(100 - hidden) + [HIDDEN[reason]] * hidden)) == found


def test_text_at_the_border_and_of_two_points_is_not_hidden() -> None:
    border = Character(ord("A"), (99, 199, 101, 201), 2)

    other_corners = Character(ord("A"), (105, 201, 95, 199), 2)

    assert not border.is_hidden(SHEET)
    assert not other_corners.is_hidden(SHEET)


@pytest.mark.parametrize(
    ("height", "count", "found"),
    [
        (98, 299, set()),
        (100, 299, set()),  # half of the page
        (102, 299, {Fault.PICTURES}),
        (102, 300, set()),
        (200, 301, set()),
    ],
)
def test_large_pictures_with_little_text(height: int, count: int, found: set[Fault]) -> None:
    assert faults(layer(good(count), (0, 0, 100, height))) == found


@pytest.mark.parametrize(
    ("pictures", "found"),
    [
        ([(0, 0, 100, 80), (0, 0, 100, 80)], set()),
        ([(0, 0, 100, 80), (0, 80, 100, 160)], {Fault.PICTURES}),
        ([(100, 160, 0, 0)], {Fault.PICTURES}),
        ([(-1e308, -1e308, 1e308, 1e308)], {Fault.PICTURES}),
        ([(NAN, 0, 1, 1)], {Fault.PICTURES}),
        ([(200, 0, 300, 200), (-300, 0, -200, 200)], set()),
    ],
    ids=["one place", "two places", "other corners", "very large", "no number", "outside"],
)
def test_the_part_under_pictures(pictures: list[Box], found: set[Fault]) -> None:
    assert faults(layer(good(50), *pictures)) == found


def test_a_blank_page_needs_no_ocr() -> None:
    space = Character(ord(" "), INSIDE, 10)

    assert choose(layer([])) == Choice.BLANK
    assert choose(layer([space] * 60)) == Choice.BLANK
    assert choose(layer([], marks=1)) == Choice.OCR
    assert choose(layer([], (0, 0, 1, 1))) == Choice.OCR
    assert choose(layer([HIDDEN["invisible"]])) == Choice.OCR


def test_no_text_of_a_page_is_shown() -> None:
    assert "65" not in repr(layer(good(1))) + repr(good(1))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(("slanted", "found"), [(4, set()), (5, set()), (6, {Fault.SLANTED})])
def test_the_part_of_text_that_is_not_straight(slanted: int, found: set[Fault]) -> None:
    across = [Character(ord("A"), INSIDE, 10, angle=0.6)] * slanted

    assert faults(layer(good(100 - slanted) + across)) == found


@pytest.mark.covers("FR-22")
def test_a_page_with_a_form_field_or_a_note_needs_ocr() -> None:
    """Its text is on the page, but not in the text layer."""
    page = Layer(SHEET, good(99), notes=1)

    assert faults(page) == {Fault.NOTES}
    assert choose(page) == Choice.OCR
    assert choose(Layer(SHEET, [], notes=1)) == Choice.OCR
