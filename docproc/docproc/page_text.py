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
# Of the size of the text. A gap above SPACE ends a word. A gap between the two does it only together
# with a hint: a hidden character, or white space that PDFium added. Else it is wide lettering.
WORD_GAP = 0.15
SPACE = 1.0
ADDED_SPACE = 0.05  # a space that PDFium added counts above this gap
OTHER_LINE = 0.1

_SOFT_HYPHEN = "\u00ad"
_LINE_ENDS = "\r\n"
_HIDDEN = "\0"  # a hint that a hidden character stood here
_MARKS = ("Mn", "Mc", "Me", "Sk")

type Kind = Literal["TITLE", "TEXT", "TABLE", "LIST", "HEADER", "FOOTER", "PICTURE"]


class TooMuchText(Exception):
    """The page has more characters or words than a page set may hold."""


@dataclass(frozen=True)
class Word:
    """One word with its place from 0 to 1. A text layer is sure, so its confidence is 100."""

    text: str = field(repr=False)
    box: Box
    confidence: int = 100
    number: int = field(default=0, compare=False)  # its place in the order of the file
    apart_from: int = field(default=-1, compare=False)  # the word behind the white space after it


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

    def add_space(self, one: Character) -> None:
        if one.added and self._parts and quarter(self._parts[-1].angle) is not None:
            self.between += one.text
        elif one.text in _LINE_ENDS:
            self.end_line()
        else:
            self._end_word(closed=True)

    def add(self, one: Character) -> None:
        if self._parts and quarter(one.angle) is not None:
            begin = _on_line(one)[0]
            gap = (begin - self._end) / max(self._parts[-1].size, one.size, 1e-9)
            # PDFium also adds spaces where no gap is.
            is_space = " " in self.between and gap > ADDED_SPACE
            if is_space or gap > (WORD_GAP if self.between else SPACE) or self._is_elsewhere(one):
                if any(sign in self.between for sign in _LINE_ENDS):
                    self.end_line()
                else:
                    self._end_word(closed=is_space)
        self.between = ""
        self._parts.append(one)
        self._end = max(self._end, _on_line(one)[1])

    def _is_elsewhere(self, one: Character) -> bool:
        """On another line, like the raised sign of a note, or before the last letter."""
        before = self._parts[-1]
        (last, _, line), (begin, _, other_line) = _on_line(before), _on_line(one)
        large = max(before.size, one.size)
        if abs(line - other_line) > OTHER_LINE * large:
            return True
        # A mark can stand on its letter.
        is_mark = any(unicodedata.category(sign.text) in _MARKS for sign in (before, one))
        return begin - last < -WORD_GAP * large and not is_mark

    def _end_word(self, closed: bool = False) -> None:
        text = clean("".join(one.text for one in self._parts))
        if text:
            box = self._sheet.place(around([one.box for one in self._parts]))
            self._count += 1
            after = self._count + 1 if closed else -1
            self._words.append(Word(text, box, number=self._count, apart_from=after))
        self._parts.clear()
        self.between = ""
        self._end = -math.inf

    def end_line(self) -> None:
        self._end_word()
        if self._words:
            self.lines.append((tuple(self._words),))
        self._words = []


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
