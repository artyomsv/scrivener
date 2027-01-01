"""Counts the rows of a fax picture (ITU-T T.4 and T.6). It keeps only one row at a time.

PDFium says nothing when a fax ends too early or has wrong bytes, and draws the rest white.
"""

from collections.abc import Iterable

from docproc.pdf_copy import Broken

_WHITE = """00110101 000111 0111 1000 1011 1100 1110 1111 10011 10100 00111 01000 001000 000011 110100
110101 101010 101011 0100111 0001100 0001000 0010111 0000011 0000100 0101000 0101011 0010011 0100100
0011000 00000010 00000011 00011010 00011011 00010010 00010011 00010100 00010101 00010110 00010111
00101000 00101001 00101010 00101011 00101100 00101101 00000100 00000101 00001010 00001011 01010010
01010011 01010100 01010101 00100100 00100101 01011000 01011001 01011010 01011011 01001010 01001011
00110010 00110011 00110100
11011 10010 010111 0110111 00110110 00110111 01100100 01100101 01101000 01100111 011001100 011001101
011010010 011010011 011010100 011010101 011010110 011010111 011011000 011011001 011011010 011011011
010011000 010011001 010011010 011000 010011011"""
_BLACK = """0000110111 010 11 10 011 0011 0010 00011 000101 000100 0000100 0000101 0000111 00000100
00000111 000011000 0000010111 0000011000 0000001000 00001100111 00001101000 00001101100 00000110111
00000101000 00000010111 00000011000 000011001010 000011001011 000011001100 000011001101 000001101000
000001101001 000001101010 000001101011 000011010010 000011010011 000011010100 000011010101
000011010110 000011010111 000001101100 000001101101 000011011010 000011011011 000001010100
000001010101 000001010110 000001010111 000001100100 000001100101 000001010010 000001010011
000000100100 000000110111 000000111000 000000100111 000000101000 000001011000 000001011001
000000101011 000000101100 000001011010 000001100110 000001100111
0000001111 000011001000 000011001001 000001011011 000000110011 000000110100 000000110101
0000001101100 0000001101101 0000001001010 0000001001011 0000001001100 0000001001101 0000001110010
0000001110011 0000001110100 0000001110101 0000001110110 0000001110111 0000001010010 0000001010011
0000001010100 0000001010101 0000001011010 0000001011011 0000001100100 0000001100101"""
_LONG = """ 00000001000 00000001100 00000001101 000000010010 000000010011 000000010100 000000010101
000000010110 000000010111 000000011100 000000011101 000000011110 000000011111"""
# 0 to 63, and then each step of 64.
_RUNS = [*range(64), *range(64, 2_561, 64)]
_PASS, _ACROSS, _NONE = 90, 91, 99
# How a change stands to the one in the row above it, in pixels.
_MODES = {
    "1": 0,
    "011": 1,
    "000011": 2,
    "0000011": 3,
    "010": -1,
    "000010": -2,
    "0000010": -3,
    "0001": _PASS,
    "001": _ACROSS,
}
_LONGEST = 13
_ZEROS = 11  # before the 1 of the sign for the end of a line


def _table(codes: Iterable[tuple[str, int]]) -> list[tuple[int, int]]:
    """For the next 13 bits: what they say, and how many of them say it."""
    table = [(_NONE, 0)] * 2**_LONGEST
    for code, said in codes:
        free = 2 ** (_LONGEST - len(code))
        first = int(code, 2) * free
        table[first : first + free] = [(said, len(code))] * free
    return table


_COLOURS = [_table(zip((one + _LONG).split(), _RUNS, strict=True)) for one in (_WHITE, _BLACK)]
_WAYS = _table(_MODES.items())


def check(data: bytes, columns: int, rows: int, kind: int, *, is_aligned: bool) -> None:
    """Broken: it does not have exactly these rows, each with its last column.

    "kind" is /K: below 0 each row follows the one above it, at 0 none does, and above 0 some do.
    """
    fax = _Fax(data, columns)
    above: list[int] = []
    for _ in range(rows):
        if is_aligned:
            fax.at += -fax.at % 8
        has_sign = fax.skip_sign()
        if has_sign if kind < 0 else kind > 0 and not has_sign:
            raise Broken
        is_alone = kind == 0 or (kind > 0 and fax.bit())
        above = fax.row_alone() if is_alone else fax.row_below(above)
    # Behind the last row there is nothing, or the sign for the end: two or more times.
    if not fax.has_more():
        return
    if fax.skip_sign() and kind > 0:
        fax.at += 1
    if fax.has_more() and not fax.skip_sign():
        raise Broken


class _Fax:
    """A row is the list of its changes: at the first one white ends, at the second one black."""

    def __init__(self, data: bytes, columns: int) -> None:
        self.at = 0
        self._data = data
        self._columns = columns

    def bit(self) -> int:
        self.at += 1
        return self._next_bits(1, self.at - 1)

    def _next_bits(self, count: int, at: int) -> int:
        """Behind the end there are only zeros, and they are no code."""
        four = self._data[at >> 3 : (at >> 3) + 4].ljust(4, b"\0")
        return int.from_bytes(four) >> (32 - count - (at & 7)) & ((1 << count) - 1)

    def has_more(self) -> bool:
        rest = self._data[(self.at + 7) // 8 :]
        return self._next_bits(-self.at % 8, self.at) > 0 or rest.strip(b"\0\r\n") != b""

    def skip_sign(self) -> bool:
        """The sign for the end of a line can have more zeros before it."""
        if self._next_bits(_ZEROS, self.at):
            return False
        first = (self.at + _ZEROS) >> 3
        rest = self._data[first : first + 9]
        while rest and not rest.strip(b"\0"):
            first += len(rest)
            rest = self._data[first : first + 4_096]
        if not rest:
            return False
        empty = len(rest) - len(rest.lstrip(b"\0"))
        at = max(self.at + _ZEROS, (first + empty) * 8)
        while not self._next_bits(1, at):
            at += 1
        self.at = at + 1
        return True

    def _code(self, table: list[tuple[int, int]]) -> int:
        said, size = table[self._next_bits(_LONGEST, self.at)]
        if not size:
            raise Broken
        self.at += size
        return said

    def _run(self, is_black: bool) -> int:
        """The length of one colour. A long one has several codes, and the last one is below 64."""
        size = 0
        while True:
            part = self._code(_COLOURS[is_black])
            size += part
            if size > self._columns:
                raise Broken
            if part < 64:
                return size

    def row_alone(self) -> list[int]:
        row: list[int] = []
        at, is_black = 0, False
        while at < self._columns:
            at += self._run(is_black)
            self._change(row, at)
            is_black = not is_black
        return row

    def row_below(self, above: list[int]) -> list[int]:
        row: list[int] = []
        above = [*above, *[self._columns] * 3]
        at, next_one, is_black = -1, 0, False
        while at < self._columns:
            # The next change above that goes from this colour to the other one.
            while next_one and above[next_one - 1] > at:
                next_one -= 1
            while above[next_one] < self._columns and (
                above[next_one] <= at or next_one % 2 != is_black
            ):
                next_one += 1
            way = self._code(_WAYS)
            if way == _PASS:
                at = above[next_one + 1]
            elif way == _ACROSS:
                at = max(at, 0)
                for colour in (is_black, not is_black):
                    at += self._run(colour)
                    self._change(row, at)
            else:
                if above[next_one] + way <= at:
                    raise Broken
                at = above[next_one] + way
                self._change(row, at)
                is_black = not is_black
        return row

    def _change(self, row: list[int], at: int) -> None:
        """A colour without a length is no change."""
        if at > self._columns:
            raise Broken
        if row and row[-1] == at:
            row.pop()
        elif at < self._columns:
            row.append(at)
