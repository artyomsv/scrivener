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
MIN_GAP = 0.1  # of the size of the text
SMALL_SIGN = 0.95  # of the size of the sign beside it. A browser makes a raised sign with 0.83

_SOFT_HYPHEN = "\u00ad"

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
    """The words of a text layer in the order of the file. White space ends a word.

    Hidden characters are left out: a person who compares the text with the picture cannot see them.
    """
    lines: list[Line] = []
    words: list[Word] = []
    visible = 0
    after_hidden = False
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
        if one.text in "\r\n":
            end_line()
        elif one.is_space:
            end_word()
        elif not one.is_hidden(sheet):
            visible += 1
            if visible > MAX_CHARACTERS:
                raise TooMuchText
            if parts and (
                (after_hidden and _is_apart(parts[-1], one)) or _is_raised(parts[-1], one)
            ):
                end_word()
            after_hidden = False
            parts.append(one)
        else:
            after_hidden = True
    end_line()
    return lines


def _is_apart(one: Character, other: Character) -> bool:
    """A hidden sign between two numbers leaves a gap that a person sees."""
    (a0, b0, a1, b1), (c0, d0, c1, d1) = around([one.box]), around([other.box])
    return max(c0 - a1, a0 - c1, d0 - b1, b0 - d1) > MIN_GAP * one.size


def _is_raised(one: Character, other: Character) -> bool:
    """The sign of a note behind an amount is no digit of it. It is smaller and on another height."""
    small, large = sorted((one.size, other.size))
    return small < SMALL_SIGN * large and abs(_foot(one) - _foot(other)) > MIN_GAP * large


def _foot(one: Character) -> float:
    """The height of the line as its reader sees it. A larger number is higher."""
    x0, y0, x1, y1 = around([one.box])
    lower, upper = {90: (-x1, -x0), 180: (-y1, -y0), 270: (x0, x1)}.get(
        quarter(one.angle) or 0, (y0, y1)
    )
    return lower + (upper - lower) * FOOT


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
