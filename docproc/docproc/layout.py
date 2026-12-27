"""Makes the blocks of a page from the places of its text (part 05, section 6.4). Pure functions.

A PDF has no lines, columns or tables, only characters with a place. All limits are here. Lengths are
in points on the upright page, and y goes down.
"""

import heapq
import math
import re
from bisect import bisect_left, bisect_right
from collections.abc import Iterable, Iterator, Sequence
from dataclasses import dataclass, field, replace
from itertools import pairwise

from docproc.page_text import (
    BOX_GAP,
    MAX_BLOCKS,
    MINUS,
    NUMBER_GAP,
    OTHER_LINE,
    OTHER_SIZE,
    SPACE,
    WORD_GAP,
    Block,
    Doubt,
    Kind,
    Line,
    Word,
    are_cents,
    are_of_number,
    clean,
    is_other_size,
    is_part_of_number,
    is_point,
    is_torn,
    lines_of,
)
from docproc.places import ABOVE, BELOW, FOOT, Box, Sheet, around, quarter, turned_place
from docproc.text_layer import Character, Layer

# In heights of the text.
SAME_LINE = 0.35  # between the lines on which two words stand, of the lower one
TOUCHED_LINE = 0.5  # raised cents can be so far above the line of their number
NEAR_ROWS = 3  # above and below a number, to see if it fits to one of them
SAME_CELL = 0.7  # between two words side by side
SAME_NUMBER = 0.32  # between two numbers: they can be two amounts in two columns
SAME_BLOCK = 0.7  # between two lines
SAME_TABLE = 1.5  # between two rows
TITLE_SIZE = 1.2

RUNNING_TEXT = 30  # characters of a line that is no cell of a table
MIN_COLUMN_LINES = 3
MAX_SPLITS = 3  # columns in columns
MAX_CELL_LINES = 2  # more lines of one cell, between two rows
MAX_COLUMNS = 40
MAX_LINES_OF_NAME = 3  # of a title, a header or a footer
EDGE = 0.06  # of the page height: header and footer
MIN_PICTURE = 0.01  # of the page
MAX_PICTURES = 100
MAX_LOOKS = 1_000_000  # at two pieces that can touch. More are on one place

SMALL_SIGN = 0.95  # of the height beside it. A browser makes a raised sign with 0.83

_SHORT = 3  # letters beside a number, like a currency
# 1 000.00 is one number, but "1" and "100.00" can be a quantity and a price.
_BEGIN, _NEXT = re.compile(r"\D?\d{1,3}"), re.compile(r"\d{3}(\D.*)?")
_STEPS = 200  # places where a gap between two columns of text can be
_BULLETS = frozenset("•◦‣▪■●∙·")
_SIGNS = _BULLETS | frozenset("-*\u2013\u2014")


@dataclass(frozen=True)
class _Piece:
    """Words side by side on one line, with no wide gap between them."""

    words: list[Word] = field(repr=False)
    box: Box

    @property
    def height(self) -> float:
        return self.box[3] - self.box[1]

    @property
    def base(self) -> float:
        """The height of the line on which the words stand."""
        return self.box[3] - self.height * FOOT

    @property
    def is_running_text(self) -> bool:
        return sum(len(word.text) + 1 for word in self.words) > RUNNING_TEXT


type _Row = list[_Piece]


def blocks_of(layer: Layer) -> list[Block]:
    """The blocks in reading order. Text in another direction than the page comes last."""
    upright, others = _directions(layer)
    size = _upright_size(layer.sheet)
    pieces = [piece for row in _lines(upright, layer.sheet) for piece in row]
    usual = _usual_height(pieces)
    blocks = [
        block
        for zone in _zones(pieces, size[0])
        for block in _blocks_of_zone(_rows(zone), usual, size[1])
    ]
    for turn, characters in others.items():
        lines = _aside(turn, characters, layer.sheet)
        if lines:
            blocks.append(_block("TEXT", lines))
    results = _with_pictures(blocks, layer)
    if len(results) > MAX_BLOCKS:
        raise Doubt("too many blocks")
    return results


def _aside(turn: int | None, characters: list[Character], sheet: Sheet) -> list[Line]:
    """Lines in another direction. They pass the same checks, as if the page is turned to them."""
    if turn is None:
        return lines_of(characters, sheet)  # without a digit
    back = (sheet.turned - turn) % 360
    return [
        ([replace(word, box=turned_place(word.box, back)) for one in row for word in one.words],)
        for row in _lines(characters, replace(sheet, turned=turn))
    ]


def _lines(characters: list[Character], sheet: Sheet) -> list[_Row]:
    size = _upright_size(sheet)
    words = [word for line in lines_of(characters, sheet) for cell in line for word in cell]
    return _rows([_piece([word], size) for word in words])


def _directions(layer: Layer) -> tuple[list[Character], dict[int | None, list[Character]]]:
    """The characters by their direction. White space has none, so it stays with the one before it."""
    groups: dict[int | None, list[Character]] = {layer.sheet.turned: []}
    now: int | None = layer.sheet.turned
    for one in layer.characters:
        if not one.is_space:
            before, now = now, quarter(one.angle)
            if before != now:
                # The next word in this direction is another one.
                groups.setdefault(now, []).append(Character(ord("\n"), (0, 0, 0, 0), 0))
        groups[now].append(one)
    return groups.pop(layer.sheet.turned), groups


def _upright_size(sheet: Sheet) -> tuple[float, float]:
    width, height = sheet.width, sheet.height
    return (height, width) if sheet.turned % 180 else (width, height)


def _piece(words: list[Word], size: tuple[float, float]) -> _Piece:
    x0, y0, x1, y1 = around([word.box for word in words])
    return _Piece(words, (x0 * size[0], y0 * size[1], x1 * size[0], y1 * size[1]))


# --- Lines


def _rows(pieces: Iterable[_Piece]) -> list[_Row]:
    """The pieces on one line, from left to right. Pieces with a small gap between them become one."""
    rows: list[_Row] = []
    for piece in sorted(pieces, key=lambda one: one.base):
        if rows and _is_on_line(_largest(rows[-1]), piece):
            # The largest one is the first of the row.
            at = 0 if piece.height > rows[-1][0].height else len(rows[-1])
            rows[-1].insert(at, piece)
        else:
            rows.append([piece])
    rows = _with_small_text(rows)
    _look_for_doubt(rows)
    return [_joined(sorted(row, key=lambda one: one.box[0])) for row in rows]


def _largest(row: _Row) -> _Piece:
    return row[0]


def _is_on_line(above: _Piece, below: _Piece) -> bool:
    return below.base - above.base <= SAME_LINE * min(above.height, below.height)


def _with_small_text(rows: list[_Row]) -> list[_Row]:
    """Puts small text on the line of the large text beside it: the sign of a note, or a label.

    Not when the large text already has such text on its line.
    """
    results: list[_Row] = []
    for at, row in enumerate(rows):
        large = _largest(row)
        above: list[_Row] = []
        while results and _is_beside(_largest(results[-1]), large):
            above.append(results.pop())
        heights = sorted(one.height for one in row)
        own = [one for one in above if _has_height_of(one, heights)]
        small = [one for one in above if one not in own]
        near = [one[0] for one in small]
        if at + 1 < len(rows) and _is_beside(_largest(rows[at + 1]), large) and near:
            near.append(_largest(rows[at + 1]))
        if _has_digit(row) and any(map(_is_same_size, near, near[1:])):
            raise Doubt("a number beside two lines of small text")
        results.extend(reversed(own))
        results.append(row + [piece for one in small for piece in one])
    return results


def _look_for_doubt(rows: list[_Row]) -> None:
    """A number that stands a little beside its line must not fit to another line too."""
    looks = 0
    for at, row in enumerate(rows):
        line = _largest(row)
        numbers = [piece for piece in row if _has_digit([piece])]
        off = [
            one
            for one in numbers
            if len(row) == 1
            or abs(one.base - line.base) * (ABOVE + BELOW) > OTHER_LINE * one.height
        ]
        _look_for_places(numbers)
        edges = _Edges(numbers)
        for other in rows[max(at - NEAR_ROWS, 0) : at] + rows[at + 1 : at + 1 + NEAR_ROWS]:
            if any(_is_beside(one, _largest(other)) for one in off):
                raise Doubt("a number that fits to two lines")
            for one in other if numbers else ():
                near = edges.near(one)
                looks += len(near)
                if looks > MAX_LOOKS:
                    raise Doubt("too much text on one place")
                if any(_is_part_beside(number, one) for number in near):
                    raise Doubt("a number that touches another line")


def _look_for_places(numbers: list[_Piece]) -> None:
    """Two numbers of a line that stand on each other. After it, only a few can be at one place."""
    row = sorted(numbers, key=lambda one: one.box[0])
    for left, right in pairwise(row):
        size = min(left.height, right.height) / (ABOVE + BELOW)
        if right.box[0] - left.box[0] < NUMBER_GAP * size:
            raise Doubt("two numbers stand on each other")


def _is_part_beside(small: _Piece, large: _Piece) -> bool:
    """A smaller number at an end of this piece, or cents a little behind it."""
    if not _is_beside(small, large, TOUCHED_LINE):
        return False
    gaps = small.box[0] - large.box[2], large.box[0] - small.box[2]
    return min(map(abs, gaps)) <= WORD_GAP * large.height or (
        0 <= gaps[0] <= SPACE * large.height
        and are_cents(large.words[-1].text, small.words[0].text, 0)
    )


class _Edges:
    """The numbers of a row by their begin and their end, so nobody compares each with each."""

    def __init__(self, numbers: list[_Piece]) -> None:
        self._sorted = [sorted(numbers, key=lambda one: one.box[side]) for side in (0, 2)]
        self._places = [
            [one.box[side] for one in row] for side, row in zip((0, 2), self._sorted, strict=True)
        ]

    def near(self, large: _Piece) -> list[_Piece]:
        """The numbers that begin at the end of this piece, or a little behind it, or end at its begin."""
        begin, end = large.box[2], large.box[0]
        close, far = WORD_GAP * large.height, SPACE * large.height
        return self._between(0, begin - close, begin + far) + self._between(
            1, end - close, end + close
        )

    def _between(self, side: int, low: float, high: float) -> list[_Piece]:
        places = self._places[side]
        return self._sorted[side][bisect_left(places, low) : bisect_right(places, high)]


def _is_beside(small: _Piece, large: _Piece, limit: float = SAME_LINE) -> bool:
    return (
        small.height < SMALL_SIGN * large.height
        and abs(large.base - small.base) <= limit * large.height
    )


def _has_height_of(row: _Row, heights: list[float]) -> bool:
    for one in row:
        at = bisect_left(heights, one.height / OTHER_SIZE)
        if at < len(heights) and heights[at] <= one.height * OTHER_SIZE:
            return True
    return False


def _is_same_size(one: _Piece, other: _Piece) -> bool:
    return not is_other_size(one.height, other.height)


def _has_digit(row: _Row) -> bool:
    return any(sign.isdigit() for one in row for word in one.words for sign in word.text)


def _joined(row: _Row) -> _Row:
    groups: list[tuple[list[Word], list[Box]]] = []
    end = 0.0
    whole = _whole_words(row)
    _look_for_boxes(whole)
    for piece in whole:
        height = min(piece.height, groups[-1][1][-1][3] - groups[-1][1][-1][1]) if groups else 0
        gap = piece.box[0] - end
        numbers = groups and _are_two_numbers(groups[-1][0][-1], piece.words[0])
        if groups and gap <= (SAME_NUMBER if numbers else SAME_CELL) * height:
            groups[-1][0].extend(piece.words)
            groups[-1][1].append(piece.box)
            end = max(end, piece.box[2])
        else:
            groups.append((list(piece.words), [piece.box]))
            end = piece.box[2]
    return [_Piece(words, around(boxes)) for words, boxes in groups]


def _whole_words(row: _Row) -> _Row:
    """A letter can be a text of its own, and in any order in the file. Those that touch are one word."""
    groups: list[_Row] = []
    for piece in row:
        if groups and _is_touched(groups[-1][-1], piece):
            groups[-1].append(piece)
        else:
            groups.append([piece])
    return [group[0] if len(group) == 1 else _one_word(group) for group in groups]


def _look_for_boxes(row: _Row) -> None:
    """A form has a box for each digit of a number, but a table also has cells with one digit."""
    signs = [piece.words[0].text if len(piece.words) == 1 else "" for piece in row]
    if len(signs) == 3 and signs[1] == "/":
        return  # the page number "1 / 3"
    digits = 0
    for at, (piece, text) in enumerate(zip(row, signs, strict=True)):
        digits = digits + text.isdigit() if is_part_of_number(text) else 0
        if digits > 2:
            raise Doubt("a number with one digit in each box")
        if at and _are_boxes(row[at - 1], piece):
            raise Doubt("a number in parts")
        if 0 < at < len(row) - 1 and is_point(text):
            before, after = row[at - 1].words[-1].text, row[at + 1].words[0].text
            if before[-1].isdigit() and after[0].isdigit():
                raise Doubt("a point that stands alone in a number")


def _are_boxes(left: _Piece, right: _Piece) -> bool:
    """Two signs of a number with a gap between them that is no white space of the file."""
    one, other = left.words[-1], right.words[0]
    if len(left.words) + len(right.words) > 2 or (one.spaced and one.apart_from == other.number):
        return False
    signs = one.text, other.text
    size = max(left.height, right.height) / (ABOVE + BELOW)
    return (
        all(map(is_part_of_number, signs))
        and are_of_number(*signs)
        and not any(sign in MINUS for sign in signs)  # it can stand apart
        and right.box[0] - left.box[2] < BOX_GAP * size
        and abs(right.base - left.base) <= OTHER_LINE * size
    )


def _is_touched(left: _Piece, right: _Piece) -> bool:
    size = max(left.height, right.height) / (ABOVE + BELOW)
    gap = (right.box[0] - left.box[2]) / size if size > 0 else 0
    if gap < -WORD_GAP and _has_digit([left]) and _has_digit([right]):
        raise Doubt("two numbers stand on each other")
    same_line = abs(right.base - left.base) <= OTHER_LINE * size
    other_size = is_other_size(left.height, right.height)
    texts = left.words[-1].text, right.words[0].text
    can_be_cents = are_cents(*texts, gap) and right.height <= left.height
    if can_be_cents and not same_line:
        raise Doubt("a number in parts")
    if left.words[-1].apart_from == right.words[0].number:
        return False
    if is_torn(*texts, gap, same_line) and (gap > WORD_GAP or not same_line):
        raise Doubt("a number in parts")
    if can_be_cents and other_size:
        raise Doubt("a number in two sizes")
    if not same_line or abs(gap) > WORD_GAP:
        return False
    smaller = min(left.height, right.height) / (ABOVE + BELOW)
    if are_of_number(*texts) and abs(gap) * size > NUMBER_GAP * smaller:
        raise Doubt("one number or two with a small gap")
    return True


def _one_word(group: _Row) -> _Piece:
    """Only the words where two pieces touch become one. The others stay."""
    words: list[list[Word]] = []
    for piece in group:
        first, *others = piece.words
        if words:
            words[-1].append(first)
        else:
            words.append([first])
        words.extend([other] for other in others)
    joined = [
        Word(
            clean("".join(one.text for one in parts)),
            around([one.box for one in parts]),
            number=parts[0].number,
            apart_from=parts[-1].apart_from,
            spaced=parts[-1].spaced,
        )
        for parts in words
    ]
    return _Piece(joined, around([piece.box for piece in group]))


def _are_two_numbers(one: Word, other: Word) -> bool:
    if _BEGIN.fullmatch(one.text) and _NEXT.fullmatch(other.text):
        if one.spaced and one.apart_from == other.number:
            return False
        first, second = ((word.box[2] - word.box[0]) / len(word.text) for word in (one, other))
        gap = other.box[0] - one.box[2]
        if max(abs(first - second), abs(gap - second)) < second / 20:
            raise Doubt("one number with a space or two numbers")
    return all(
        any(map(str.isdigit, word.text)) and not any(map(str.isalpha, word.text))
        for word in (one, other)
    )


def _usual_height(pieces: Sequence[_Piece]) -> float:
    """The height of the character in the middle, when all are sorted by their height."""
    heights = sorted((one.height, sum(len(word.text) for word in one.words)) for one in pieces)
    left = sum(count for _, count in heights) / 2
    for height, count in heights:
        left -= count
        if left <= 0:
            return height
    return 0


# --- Columns of running text


def _zones(pieces: list[_Piece], width: float, splits: int = MAX_SPLITS) -> Iterator[list[_Piece]]:
    """Parts of the page in reading order. Two columns of running text are read one after the other.

    A table also has columns, but its cells are short. It stays in one zone.
    """
    gap = _gap(pieces, width) if splits else None
    if gap is None:
        yield pieces
        return
    waiting: list[_Piece] = []
    beside: list[_Piece] = []
    # The empty row is only the end.
    for row in [*_rows(pieces), []]:
        if row and not _is_across(row, gap):
            beside.extend(row)
            continue
        left = [one for one in beside if one.box[2] <= gap]
        right = [one for one in beside if one.box[2] > gap]
        if _is_text_column(left) and _is_text_column(right):
            if waiting:
                yield waiting
            yield from _zones(left, width, splits - 1)
            yield from _zones(right, width, splits - 1)
            waiting = []
        else:
            waiting.extend(beside)
        beside = []
        waiting.extend(row)
    if waiting:
        yield waiting


def _is_across(row: _Row, gap: float) -> bool:
    """A line over both columns. Also a text on the left and its number on the right, like a total."""
    if any(one.box[0] < gap < one.box[2] for one in row):
        return True
    right = [word for one in row if one.box[0] >= gap for word in one.words]
    if not right or row[0].box[2] > gap:
        return False
    short = not any(one.is_running_text for one in row)
    letters = sum(sign.isalpha() for word in right for sign in word.text)
    return any(
        sign.isdigit()
        for one in row
        if short or (letters <= _SHORT and one.box[0] >= gap)
        for word in one.words
        for sign in word.text
    )


def _gap(pieces: Iterable[_Piece], width: float) -> float | None:
    """The place that the fewest lines cross and that has lines of running text on both sides."""
    long = [one for one in pieces if one.is_running_text]
    begins, ends = [0] * (_STEPS + 1), [0] * (_STEPS + 1)
    for one in long:
        begins[min(int(one.box[0] / width * _STEPS), _STEPS)] += 1
        ends[min(int(one.box[2] / width * _STEPS) + 1, _STEPS)] += 1
    best, best_step, left, begun = len(long), None, 0, 0
    for step in range(_STEPS):
        left += ends[step]
        right = len(long) - begun
        if min(left, right) >= MIN_COLUMN_LINES and len(long) - left - right < best:
            best, best_step = len(long) - left - right, step
        begun += begins[step]
    return None if best_step is None else best_step * width / _STEPS


def _is_text_column(pieces: list[_Piece]) -> bool:
    long = sum(one.is_running_text for one in pieces)
    return long >= MIN_COLUMN_LINES and long * 2 > len(pieces)


# --- Tables


def _blocks_of_zone(rows: list[_Row], usual: float, page_height: float) -> Iterator[Block]:
    at = 0
    lines: list[_Row] = []
    while at < len(rows):
        end = _end_of_table(rows, at)
        cells = _cells(rows[at:end]) if end else None
        if cells is None:
            lines.extend(rows[at : end or at + 1])
        else:
            yield from _paragraphs(lines, usual, page_height)
            lines = []
            yield _block("TABLE", cells)
        at = end or at + 1
    yield from _paragraphs(lines, usual, page_height)


def _end_of_table(rows: list[_Row], begin: int) -> int:
    """Behind the last row of the table that begins here, or 0. It has two rows with two cells."""
    if len(rows[begin]) < 2:
        return 0
    last = begin
    for at in range(begin + 1, len(rows)):
        if _distance(rows[at - 1], rows[at]) > SAME_TABLE or at - last > MAX_CELL_LINES + 1:
            break
        if len(rows[at]) > 1:
            last = at
    return last + 1 if last > begin else 0


def _distance(above: _Row, below: _Row) -> float:
    """The free space between two lines, in heights of the smaller one. A raised sign does not count."""
    space = min(one.box[1] for one in below) - max(one.box[3] for one in above)
    height = min(_height(above), _height(below))
    return space / height if height > 0 else float(space > 0) * (SAME_TABLE + 1)


def _cells(rows: list[_Row]) -> list[Line] | None:
    """The words of each cell. None when there are too many columns for a table."""
    columns = _columns(rows)
    if columns is None:
        return None
    grid: list[list[list[Word]]] = []
    for row in rows:
        cells: list[list[Word]] = [[] for _ in columns]
        at = 0
        for piece in row:
            # Never back to the left: the order of the words on the line stays.
            shared = [_shared(column, piece) for column in columns[at:]]
            at += shared.index(max(shared))
            cells[at].extend(piece.words)
        grid.append(cells)
    return list(grid)


def _columns(rows: list[_Row]) -> list[tuple[float, float]] | None:
    """The part that all pieces of a column share, so two pieces side by side are never in one column.

    The narrow pieces come first. A piece over two columns makes none.
    """
    columns: list[tuple[float, float]] = []
    pieces = [piece for row in rows for piece in row]
    for piece in sorted(pieces, key=lambda one: one.box[2] - one.box[0]):
        under = [n for n, column in enumerate(columns) if _shared(column, piece) > 0]
        if not under:
            columns.append((piece.box[0], piece.box[2]))
        elif len(under) == 1:
            begin, end = columns[under[0]]
            columns[under[0]] = max(begin, piece.box[0]), min(end, piece.box[2])
        if len(columns) > MAX_COLUMNS:
            return None
    return sorted(columns)


def _shared(column: tuple[float, float], piece: _Piece) -> float:
    return min(column[1], piece.box[2]) - max(column[0], piece.box[0])


# --- Other blocks


def _paragraphs(rows: list[_Row], usual: float, page_height: float) -> Iterator[Block]:
    begin = 0
    for at in range(1, len(rows) + 1):
        if at == len(rows) or _is_new_block(rows[at - 1], rows[at]):
            part = rows[begin:at]
            lines: list[Line] = [([word for one in row for word in one.words],) for row in part]
            yield _block(_kind(part, lines, usual, page_height), lines)
            begin = at


def _is_new_block(above: _Row, below: _Row) -> bool:
    small, large = sorted((_height(above), _height(below)))
    return _distance(above, below) > SAME_BLOCK or large > small * OTHER_SIZE


def _height(row: _Row) -> float:
    return max(one.height for one in row)


def _kind(rows: list[_Row], lines: list[Line], usual: float, page_height: float) -> Kind:
    if len(rows) <= MAX_LINES_OF_NAME:
        if max(one.box[3] for one in rows[-1]) <= EDGE * page_height:
            return "HEADER"
        if min(one.box[1] for one in rows[0]) >= (1 - EDGE) * page_height:
            return "FOOTER"
    first = [line[0][0].text for line in lines]
    if first[0] in _BULLETS or (_is_marked(first[0]) and sum(map(_is_marked, first)) > 1):
        return "LIST"
    if len(rows) <= MAX_LINES_OF_NAME and _height(rows[0]) >= TITLE_SIZE * usual:
        return "TITLE"
    return "TEXT"


def _is_marked(word: str) -> bool:
    """A sign, or a short number or one letter with a dot or a bracket: "1." and "b)"."""
    name = word[:-1]
    return word in _SIGNS or (
        word[-1] in ".)"
        and ((name.isdigit() and len(name) < 3) or (name.isalpha() and len(name) == 1))
    )


def _block(kind: Kind, lines: Sequence[Line]) -> Block:
    boxes = [word.box for line in lines for cell in line for word in cell]
    return Block(kind, around(boxes), lines)


def _with_pictures(blocks: list[Block], layer: Layer) -> list[Block]:
    """Each large picture comes before the first block that begins below its upper edge."""
    known = (picture for picture in layer.pictures if all(map(math.isfinite, picture)))
    places = [layer.sheet.place(picture) for picture in known]
    large = [(size, place) for place in places if (size := _area(place)) >= MIN_PICTURE]
    for _, place in heapq.nlargest(MAX_PICTURES, large):
        at = next((n for n, one in enumerate(blocks) if one.box[1] >= place[1]), len(blocks))
        blocks.insert(at, Block("PICTURE", place))
    return blocks


def _area(place: Box) -> float:
    # Rounded, so that a picture of exactly the least size counts.
    return round((place[2] - place[0]) * (place[3] - place[1]), 8)
