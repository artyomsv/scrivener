"""Builds the text of one page with its words and blocks (part 05, section 6.4). Pure functions.

"start" and "length" count characters. No character is above U+FFFF, so Python, Java and JavaScript
count the same.
"""

import unicodedata
from collections.abc import Iterable, Sequence
from dataclasses import dataclass, field
from typing import Any, Literal

from docproc.places import FOOT, Box, Sheet, around, quarter
from docproc.text_layer import UNKNOWN, Character

MAX_CHARACTERS = 200_000
MAX_WORDS = 50_000
# Of the size of the text, between two letters of a word. A space has 0.25 or more.
WORD_GAP = 0.15
OTHER_LINE = 0.1

_SOFT_HYPHEN = "\u00ad"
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

    PDFium adds white space of its own. It is wrong when each letter is a text of its own, so only text
    that is not straight needs it. Hidden characters are left out: a person who compares the text with
    the picture cannot see them.
    """
    lines: list[Line] = []
    words: list[Word] = []
    visible = 0
    parts: list[Character] = []

    def end_word() -> None:
        text = clean("".join(one.text for one in parts))
        if text:
            words.append(Word(text, sheet.place(around([one.box for one in parts]))))
        parts.clear()

    def end_line() -> None:
        end_word()
        if words:
            lines.append((tuple(words),))
        words.clear()

    for one in characters:
        if one.is_space:
            if one.added and parts and quarter(parts[-1].angle) is not None:
                continue
            if one.text in "\r\n":
                end_line()
            else:
                end_word()
        elif not one.is_hidden(sheet):
            visible += 1
            if visible > MAX_CHARACTERS:
                raise TooMuchText
            if parts and not _is_same_word(parts[-1], one):
                end_word()
            parts.append(one)
    end_line()
    return lines


def _is_same_word(before: Character, one: Character) -> bool:
    """On the same line, and with no gap that a person sees. The sign of a note is on another line."""
    if quarter(one.angle) is None:
        return True
    (_, end, line), (begin, _, other_line) = _on_line(before), _on_line(one)
    large = max(before.size, one.size)
    if abs(line - other_line) > OTHER_LINE * large:
        return False
    # A mark can stand on its letter.
    is_mark = any(unicodedata.category(sign.text) in _MARKS for sign in (before, one))
    return begin - end <= WORD_GAP * large and (is_mark or begin - end >= -WORD_GAP * large)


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
