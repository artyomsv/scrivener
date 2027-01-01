"""Says if the numbers inside of a part are all there (part 05, section 6.3).

PDFium draws nothing, or only the first corners, when a function or a gradient has less content than
its words say. It gives no sign for it.
"""

import re

from docproc import pdf_shapes
from docproc.pdf_copy import Broken, PdfCopy, Ref, Value

_WORD = re.compile(rb"%[^\r\n]*|[{}]|[^\0\t\n\f\r {}%]+")
_NUMBER = re.compile(rb"[-+]?(?:\d+\.?\d*|\.\d+)")
# The words of a small program (ISO 32000, table 42). PDFium takes each other word for a number.
_SIGNS = frozenset(
    b"abs add atan ceiling cos cvi cvr div exp floor idiv ln log mod mul neg round sin sqrt sub"
    b" truncate and bitshift eq false ge gt le lt ne not or true xor if ifelse copy dup exch index pop"
    b" roll".split()
)
_BLOCKS = {b"if": 1, b"ifelse": 2}
_MAX_DEPTH = 100
# How many places a piece of these gradients has. It also has four colours.
_PLACES = {b"6": 12, b"7": 16}


def check(copy: PdfCopy, part: Ref, data: bytes) -> None:
    """Broken: "data", the unpacked content of this part, is too short or is no good program."""
    words = copy.words(part)
    kind = copy.get(words.get(b"/FunctionType"))
    if kind == b"0":
        _check_samples(copy, words, data)
    elif kind == b"4":
        _check_program(data)
    elif b"/ShadingType" in words:
        _check_mesh(copy, words, data)
    elif b"/CMapName" in words:
        check_end_of_map(data)


def check_end_of_map(data: bytes) -> None:
    """PDFium chooses a letter with this map when the font itself does not say which one it is."""
    if b"endcmap" not in data:
        raise Broken


def _check_samples(copy: PdfCopy, words: dict[bytes, Value], data: bytes) -> None:
    bits = copy.number(words[b"/BitsPerSample"]) * (len(copy.items(words[b"/Range"])) // 2)
    for one in copy.items(words[b"/Size"]):
        bits *= copy.number(one)
        # A hostile list can be long. So this does not wait for its end.
        if not 0 < bits <= len(data) * 8:
            raise Broken


def _check_program(data: bytes) -> None:
    open_ones: list[int] = []  # for each open block: how many blocks stand in front of this word
    at = -1
    for at, found in enumerate(one for one in _WORD.finditer(data) if one[0][:1] != b"%"):
        word = found[0]
        if word == b"{" and (open_ones or not at) and len(open_ones) < _MAX_DEPTH:
            open_ones.append(0)
        elif not open_ones:
            raise Broken
        elif word == b"}":
            open_ones.pop()
            if open_ones:
                open_ones[-1] += 1
        elif (word in _SIGNS or _NUMBER.fullmatch(word)) and open_ones[-1] == _BLOCKS.get(word, 0):
            open_ones[-1] = 0
        else:
            raise Broken
    if open_ones or at < 0:
        raise Broken


def _check_mesh(copy: PdfCopy, words: dict[bytes, Value], data: bytes) -> None:
    """Each piece is whole, and nothing stands behind the last one."""
    kind = copy.get(words[b"/ShadingType"])
    many = 1 if b"/Function" in words else pdf_shapes.colours(copy, words[b"/ColorSpace"])
    place = 2 * copy.number(words[b"/BitsPerCoordinate"])
    colour = many * copy.number(words[b"/BitsPerComponent"])
    if kind == b"5":
        row = (place + colour + 7) // 8 * copy.number(words[b"/VerticesPerRow"])
        if copy.number(words[b"/VerticesPerRow"]) < 2 or len(data) < 2 * row or len(data) % row:
            raise Broken
        return
    flag = copy.number(words[b"/BitsPerFlag"])
    if kind in _PLACES:
        first = flag + _PLACES[kind] * place + 4 * colour
        later = first - 4 * place - 2 * colour  # one side is the one of the piece before it
    else:
        later = (flag + place + colour + 7) // 8 * 8
        first = 3 * later
    at, end = 0, len(data) * 8
    while end - at >= 8 or not at:
        sign = int.from_bytes(data[at // 8 : at // 8 + 2].ljust(2, b"\0"))
        is_first = not sign >> (16 - at % 8 - flag) & 3
        if not at and not is_first:
            raise Broken
        at += first if is_first else later
    if at > end:
        raise Broken
