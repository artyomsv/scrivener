"""Says if the text layer of a PDF page is usable (part 05, section 6.1). Pure functions.

The caller reads the characters and the pictures of the page. All limits are here.
"""

import math
import unicodedata
from collections.abc import Sequence
from dataclasses import dataclass, field
from enum import Enum

from docproc.places import Box, Sheet, quarter

MIN_CHARACTERS = 50
MIN_USUAL_PERCENT = 95
MAX_UNKNOWN_PERCENT = 1
MAX_HIDDEN_PERCENT = 5
MAX_SLANTED_PERCENT = 5
MAX_PICTURE_PERCENT = 50
MIN_CHARACTERS_WITH_PICTURES = 300
MIN_SIZE = 2  # points

UNKNOWN = "\ufffd"

# Letters with their marks, digits, punctuation and symbols.
_USUAL = "LMNPS"
# Private use, half characters: no reader knows what they mean.
_NO_VALUE = ("Co", "Cs")
_CELLS = 100


@dataclass(frozen=True)
class Character:
    """One character of the text layer. "code" is its Unicode value."""

    code: int = field(repr=False)
    box: Box
    size: float  # in points on the page, after each change of the scale
    drawn: bool = True  # false for the drawing modes without a visible form
    known: bool = True  # false when the font names no Unicode value
    angle: float = 0  # degrees that its line must be turned clockwise to be upright
    added: bool = False  # true when the reader of the PDF added it. It is not in the file
    begins: bool = False  # true for the first one of a text in the file

    @property
    def text(self) -> str:
        """A character without a known value never looks like a good one.

        One above U+FFFF has no place in a page text. A few have a form below it in NFC.
        """
        if not self.known or not 0 < self.code <= 0x10FFFF:
            return UNKNOWN
        character = chr(self.code)
        if (
            unicodedata.category(character) in _NO_VALUE
            or unicodedata.normalize("NFC", character) > "\uffff"
        ):
            return UNKNOWN
        return character

    @property
    def is_space(self) -> bool:
        return self.text.isspace()

    def is_hidden(self, sheet: Sheet) -> bool:
        """Invisible, outside of the page or too small. Also when a value is no number."""
        (x0, x1), (y0, y1) = sorted(self.box[::2]), sorted(self.box[1::2])
        inside = (
            all(map(math.isfinite, (*self.box, self.size)))
            and x1 >= sheet.left
            and x0 <= sheet.right
            and y1 >= sheet.bottom
            and y0 <= sheet.top
        )
        return not (self.drawn and inside and self.size >= MIN_SIZE)


@dataclass(frozen=True)
class Layer:
    """What a page has. "marks" counts all that is drawn and is no text, also the pictures.

    "notes" counts the form fields and notes that the page shows. The layer does not have their text.
    """

    sheet: Sheet
    characters: Sequence[Character] = field(repr=False)
    pictures: Sequence[Box] = ()
    marks: int = 0
    notes: int = 0


class Fault(Enum):
    CHARACTERS = "too few characters"
    USUAL = "too few usual characters"
    UNKNOWN = "too many characters without a known value"
    HIDDEN = "too much hidden text"
    PICTURES = "large pictures and little text"
    SLANTED = "too much text that is not straight"
    NOTES = "form fields or notes with a text of their own"


class Choice(Enum):
    BLANK = "a blank page"
    TEXT_LAYER = "the text layer is usable"
    OCR = "the page needs OCR"


def choose(layer: Layer) -> Choice:
    """A blank page is found first, so it costs no OCR."""
    if not (layer.marks or layer.pictures or layer.notes or _counted(layer)):
        return Choice.BLANK
    return Choice.OCR if faults(layer) else Choice.TEXT_LAYER


def faults(layer: Layer) -> set[Fault]:
    """Compares whole numbers, so that no rounding moves a limit."""
    characters = _counted(layer)
    count = len(characters)
    usual = sum(_is_usual(one.text) for one in characters)
    unknown = sum(one.text == UNKNOWN for one in characters)
    hidden = sum(one.is_hidden(layer.sheet) for one in characters)
    slanted = sum(quarter(one.angle) is None for one in characters)
    cells = _cells_under_pictures(layer)
    results = {
        Fault.CHARACTERS: count < MIN_CHARACTERS,
        Fault.USUAL: usual * 100 < MIN_USUAL_PERCENT * count,
        Fault.UNKNOWN: unknown * 100 > MAX_UNKNOWN_PERCENT * count,
        Fault.HIDDEN: hidden * 100 > MAX_HIDDEN_PERCENT * count,
        Fault.PICTURES: cells * 100 > MAX_PICTURE_PERCENT * _CELLS**2
        and count < MIN_CHARACTERS_WITH_PICTURES,
        Fault.SLANTED: slanted * 100 > MAX_SLANTED_PERCENT * count,
        Fault.NOTES: layer.notes > 0,
    }
    return {fault for fault, failed in results.items() if failed}


def _counted(layer: Layer) -> list[Character]:
    """White space counts in no test: a reader of PDF files adds some of it by itself."""
    return [one for one in layer.characters if not one.is_space]


def _is_usual(text: str) -> bool:
    return text != UNKNOWN and unicodedata.category(text)[0] in _USUAL


def _cells_under_pictures(layer: Layer) -> int:
    """Cells of a grid of 100 x 100 whose middle is under a picture. No cell counts two times.

    Each row is one number with a bit for each cell, so many pictures cost little time.
    """
    sheet, rows = layer.sheet, [0] * _CELLS
    for picture in layer.pictures:
        if not all(map(math.isfinite, picture)):
            return _CELLS**2  # nobody knows its place, so take the careful way
        columns = _covered(picture[0], picture[2], sheet.left, sheet.width)
        bits = sum(1 << column for column in columns)
        for row in _covered(picture[1], picture[3], sheet.bottom, sheet.height):
            rows[row] |= bits
    return sum(row.bit_count() for row in rows)


def _covered(begin: float, end: float, start: float, length: float) -> range:
    low, high = sorted((edge - start) / length * _CELLS - 0.5 for edge in (begin, end))
    first = math.ceil(min(max(low, 0), _CELLS))
    last = math.floor(max(min(high, _CELLS - 1), -1))
    return range(first, last + 1)
