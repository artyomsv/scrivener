"""Builds the text of one page with its words and blocks (part 05, section 6.4). Pure functions.

"start" and "length" count characters. No character is above U+FFFF, so Python, Java and JavaScript
count the same.
"""

import math
import unicodedata
from collections.abc import Iterable, Sequence
from dataclasses import dataclass, field
from typing import Any, Literal

from docproc.places import FOOT, Box, Sheet, around, quarter
from docproc.text_layer import UNKNOWN, Character

MAX_CHARACTERS = 200_000
MAX_WORDS = 50_000
# Of the size of the text. A gap above WORD_GAP ends a word when there is a hint: a new text of the file,
# a hidden character or white space that PDFium added. Without one it is wide lettering, up to SPACE.
WORD_GAP = 0.15
SPACE = 1.0
ADDED_SPACE = 0.05  # a space that PDFium added counts above this gap
OTHER_LINE = 0.1
NUMBER_GAP = (
    0.05  # of the smaller text: between two digits, more than between the others of the number
)
TORN_GAP = 0.25  # below it, a number that ends at its point can go on
BOX_GAP = 1.5  # below it, two digits that stand alone can be one number in the boxes of a form
RAISED = 0.75  # of the larger text: digits that are higher or lower by less can be cents
OTHER_SIZE = 1.15  # above it, two texts differ in size

_SOFT_HYPHEN = "\u00ad"
_LINE_ENDS = "\r\n"
_HIDDEN = "\0"  # a hint that a hidden character stood here
_POINTS = ".,'\u2019"
_OF_NUMBER = frozenset(_POINTS + "-\u2212\u2013/")
_MARKS = ("Mn", "Mc", "Me", "Sk")

type Kind = Literal["TITLE", "TEXT", "TABLE", "LIST", "HEADER", "FOOTER", "PICTURE"]


class TooMuchText(Exception):
    """The page has more characters or words than a page set may hold."""


class Doubt(Exception):
    """A number has two readings. Nobody guesses, so OCR reads the page. The text never has content."""


@dataclass(frozen=True)
class Word:
    """One word with its place from 0 to 1. A text layer is sure, so its confidence is 100."""

    text: str = field(repr=False)
    box: Box
    confidence: int = 100
    number: int = field(default=0, compare=False)  # its place in the order of the file
    apart_from: int = field(default=-1, compare=False)  # the word behind the white space after it
    spaced: bool = field(default=False, compare=False)  # that white space is in the file


# A line of a table has one cell for each column, also for an empty one. Each other line has one.
type Cell = Sequence[Word]
type Line = Sequence[Cell]


@dataclass(frozen=True)
class Block:
    kind: Kind
    box: Box
    lines: Sequence[Line] = field(default=(), repr=False)


@dataclass(frozen=True)
class PageText:
    """The three fields of a page in the form of the page set."""

    text: str = field(repr=False)
    words: list[list[float]] = field(repr=False)
    blocks: list[dict[str, Any]]


def clean(text: str) -> str:
    """The characters of a page text. The removing comes first: it can join a letter and its mark."""
    kept = "".join(one for one in text if one in "\n\t" or not _is_removed(one))
    return "".join(
        UNKNOWN if one > "\uffff" or "\ud800" <= one <= "\udfff" else one
        for one in unicodedata.normalize("NFC", kept)
    )


def _is_removed(character: str) -> bool:
    return character == _SOFT_HYPHEN or unicodedata.category(character) == "Cc"


def lines_of(characters: Iterable[Character], sheet: Sheet) -> list[Line]:
    """The words of a text layer in the order of the file, by the places of the characters.

    White space of the file ends a word. What PDFium adds is only a hint, because it is wrong when each
    letter is a text of its own. Hidden characters are left out: a person who compares the text with
    the picture cannot see them.
    """
    reader = _Words(sheet)
    visible = 0
    for one in characters:
        if one.is_space:
            reader.add_space(one)
        elif one.is_hidden(sheet):
            reader.between += _HIDDEN
        else:
            visible += 1
            if visible > MAX_CHARACTERS:
                raise TooMuchText
            reader.add(one)
    reader.end_line()
    return reader.lines


class _Words:
    def __init__(self, sheet: Sheet) -> None:
        self.lines: list[Line] = []
        self.between = ""  # hints since the last letter
        self._sheet = sheet
        self._words: list[Word] = []
        self._count = 0
        self._parts: list[Character] = []
        self._end = -math.inf  # of the word, in the direction of reading
        self._gaps: list[float] = []  # between the digits of the number at the end of the word
        # The word before, the gap, the same line, and digits that can be the cents of it.
        self._before: tuple[str, float, bool, bool] | None = None

    def add_space(self, one: Character) -> None:
        if one.added and self._parts and quarter(self._parts[-1].angle) is not None:
            self.between += one.text
        elif one.text in _LINE_ENDS:
            self.end_line()
        else:
            self._end_word(closed=True, spaced=not one.added)

    def add(self, one: Character) -> None:
        turn = quarter(one.angle)
        if turn is None and one.text.isdigit():
            raise Doubt("a number that is not straight has no gaps to measure")
        if self._parts and turn is not None:
            self._look_at_gap(one)
        self.between = ""
        self._parts.append(one)
        self._end = max(self._end, _on_line(one)[1])

    def _look_at_gap(self, one: Character) -> None:
        """Ends the word before this letter, or notes the gap when both are of one number."""
        before = self._parts[-1]
        (last, _, line), (begin, _, other_line) = _on_line(before), _on_line(one)
        large = max(before.size, one.size, 1e-9)
        gap = (begin - self._end) / large
        # The raised sign of a note is on another line.
        same_line = abs(line - other_line) <= OTHER_LINE * large
        # A mark can stand on its letter.
        is_mark = any(unicodedata.category(sign.text) in _MARKS for sign in (before, one))
        is_back = begin - last < -WORD_GAP * large and not is_mark
        # PDFium also adds spaces where no gap is.
        is_space = " " in self.between and gap > ADDED_SPACE
        is_wide = gap > (WORD_GAP if self.between or one.begins else SPACE)
        if is_space or is_wide or is_back or not same_line:
            text = self._end_word(closed=is_space)
            if any(sign in self.between for sign in _LINE_ENDS):
                self.end_line()
            can_be_cents = (
                is_other_size(one.size, before.size)
                if same_line
                else (abs(line - other_line) <= RAISED * large)
            )
            self._before = text, gap, same_line, can_be_cents and one.size <= before.size
        elif not are_of_number("".join(sign.text for sign in self._parts[-2:]), one.text):
            self._end_number()
        elif one.begins and gap < -WORD_GAP:
            raise Doubt("two numbers stand on each other")
        elif before.text.isdigit() and one.text.isdigit() and is_other_size(before.size, one.size):
            raise Doubt("a number in two sizes")
        else:
            gap *= large / max(min(before.size, one.size), 1e-9)
            if one.begins and gap > NUMBER_GAP:
                raise Doubt("one number or two with a small gap")
            self._gaps.append(gap)

    def _end_number(self) -> None:
        """In wide lettering, all gaps of a number are the same. Else it can be two numbers."""
        usual = max(min(self._gaps), 0) if len(self._gaps) > 1 else 0
        if self._gaps and max(self._gaps) - usual > NUMBER_GAP:
            raise Doubt("one number or two with a small gap")
        self._gaps.clear()

    def _end_word(self, closed: bool = False, spaced: bool = False) -> str:
        self._end_number()
        text = clean("".join(one.text for one in self._parts))
        if text:
            if self._before:
                before, gap, same_line, can_be_cents = self._before
                if is_torn(before, text, gap, same_line) or (
                    can_be_cents and are_cents(before, text, gap)
                ):
                    raise Doubt("a number in parts")
            box = self._sheet.place(around([one.box for one in self._parts]))
            self._count += 1
            after = self._count + 1 if closed else -1
            self._words.append(Word(text, box, number=self._count, apart_from=after, spaced=spaced))
        self._before = None
        self._parts.clear()
        self._end = -math.inf
        return text

    def end_line(self) -> None:
        self._end_word()
        if self._words:
            self.lines.append((tuple(self._words),))
        self._words = []


def are_of_number(left: str, right: str) -> bool:
    """The last sign of one text and the first of the next, when they can be one number."""
    if left[-1:] in _POINTS and left[-2:-1] in _POINTS:
        return False  # a row of points that leads to a number
    signs = left[-1:], right[:1]
    return any(map(str.isdigit, signs)) and all(one.isdigit() or one in _OF_NUMBER for one in signs)


def is_torn(left: str, right: str, gap: float, same_line: bool) -> bool:
    """Digits that are texts of their own, or a number that ends at its point: "1'234." and "50"."""
    if not are_of_number(left, right) or gap < -WORD_GAP:
        return False
    if len(left) == len(right) == 1:
        return same_line and gap < BOX_GAP
    if gap >= TORN_GAP:
        return False
    at_point = (left[-1] in _POINTS and left[-2:-1].isdigit()) or (
        right[0] in _POINTS and right[1:2].isdigit()
    )
    # One raised digit behind a point is the sign of a note.
    return at_point and (same_line or len(right) > 1)


def are_cents(left: str, right: str, gap: float) -> bool:
    """Two digits behind a number, higher, lower or smaller. One digit is the sign of a note."""
    is_number = left.rstrip("".join(_OF_NUMBER))[-1:].isdigit()
    return is_number and right[:1].isdigit() and right[1:2].isdigit() and -WORD_GAP <= gap < SPACE


def is_other_size(one: float, other: float) -> bool:
    small, large = sorted((one, other))
    return large > small * OTHER_SIZE


def look_for_boxes(words: Iterable[str]) -> None:
    """The words of one line. A form has a box for each digit, but a table also has cells with one."""
    digits, before, point = 0, "", False
    for text in words:
        if text in _POINTS:
            point = before[-1:].isdigit()
        else:
            if point and text[0].isdigit():
                raise Doubt("a point that stands alone in a number")
            point = False
            digits = digits + text.isdigit() if len(text) == 1 and _is_part(text) else 0
            if digits > 2:
                raise Doubt("a number with one digit in each box")
        before = text


def _is_part(sign: str) -> bool:
    return sign.isdigit() or sign in _OF_NUMBER


def _on_line(one: Character) -> tuple[float, float, float]:
    """Begin and end in the direction of reading, and the height of the line. More is higher."""
    x0, y0, x1, y1 = around([one.box])
    match quarter(one.angle):
        case 90:
            begin, end, lower, upper = y0, y1, -x1, -x0
        case 180:
            begin, end, lower, upper = -x1, -x0, -y1, -y0
        case 270:
            begin, end, lower, upper = -y1, -y0, x0, x1
        case _:
            begin, end, lower, upper = x0, x1, y0, y1
    return begin, end, lower + (upper - lower) * FOOT


def build(blocks: Iterable[Block]) -> PageText:
    """The blocks come in reading order. One without a word is left out, but not a picture."""
    page = _Page()
    for block in blocks:
        page.add(block)
    return PageText("".join(page.parts), page.words, page.blocks)


class _Page:
    def __init__(self) -> None:
        self.parts: list[str] = []
        self.words: list[list[float]] = []
        self.blocks: list[dict[str, Any]] = []
        self._length = 0

    def add(self, block: Block) -> None:
        lines = [cells for cells in map(_cleaned, block.lines) if any(cells)]
        if not lines and block.kind != "PICTURE":
            return
        if lines and self._length:
            self._write("\n\n")
        start = self._length
        for number, cells in enumerate(lines):
            self._write("\n" if number else "")
            self._add_line(cells)
        length = self._length - start
        row = {"kind": block.kind, "start": start, "length": length, "box": list(block.box)}
        self.blocks.append(row)

    def _add_line(self, cells: Line) -> None:
        for column, cell in enumerate(cells):
            self._write("\t" if column else "")
            for number, word in enumerate(cell):
                self._write(" " if number else "")
                self.words.append([self._length, len(word.text), *word.box, word.confidence])
                self._write(word.text)
        if len(self.words) > MAX_WORDS:
            raise TooMuchText

    def _write(self, text: str) -> None:
        self.parts.append(text)
        self._length += len(text)
        if self._length > MAX_CHARACTERS:
            raise TooMuchText


def _cleaned(line: Line) -> Line:
    """A word of OCR can hold white space. It must never look like the end of a cell or line."""
    return [
        [
            Word(text, word.box, word.confidence)
            for word in cell
            if (text := " ".join(clean(word.text).split()))
        ]
        for cell in line
    ]
