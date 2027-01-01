"""Says if a JBIG2 picture has all its parts (part 05, section 6.3). It decodes no pixel.

PDFium draws a picture that breaks white from there on, and gives no fault. Office scanners use this
form, so a broken scan would look like an empty page.
"""

import struct

from docproc.pdf_copy import Broken

# The parts that draw at once: letters, half tones, and pixels of two kinds.
_DRAWS = frozenset([6, 7, 22, 23, 38, 39, 42, 43])
# These draw nothing without a part of another kind: letters need their shapes, half tones their dots.
_NEEDS = {4: 0, 6: 0, 7: 0, 20: 16, 22: 16, 23: 16}
_PAGE = 48
_END_OF_PAGE = 49
_END_OF_STRIPE = 50
_END_OF_FILE = 51
_MAX_PARTS = 100_000
_NOT_SAID = 0xFFFF_FFFF


def check(data: bytes, size: tuple[int, int], shared: bytes = b"") -> None:
    """Broken: a part is cut or missing, nothing draws, or the page has another size.

    "shared" has parts for several pictures.

    Each part says how long it is. Wrong bytes inside of a part with the right length are not found.
    """
    known: dict[int, int] = {}
    sizes: list[tuple[int, int]] = []
    try:
        kinds = _kinds(shared, known, sizes) + _kinds(data, known, sizes)
    except struct.error as error:
        raise Broken from error
    # An empty page has no part that draws. Then only the sign for its end says that nothing is cut.
    if sizes != [size] or not (_DRAWS & {*kinds} or _END_OF_PAGE in kinds):
        raise Broken


def _kinds(data: bytes, known: dict[int, int], sizes: list[tuple[int, int]]) -> list[int]:
    """The kind of each part. "known" gets them by their number, and "sizes" those of the pages."""
    kinds: list[int] = []
    stripe = 0
    at, end = 0, len(data.rstrip(b"\0\r\n"))
    while at < end:
        number, kind, needs, start, at = _part(data, at)
        found = {known.get(one) for one in needs}
        if None in found or _NEEDS.get(kind) not in {None, *found} or len(kinds) > _MAX_PARTS:
            raise Broken
        # PDFium draws nothing that stands behind the end.
        if kinds and kinds[-1] in (_END_OF_PAGE, _END_OF_FILE) and kind != _END_OF_FILE:
            raise Broken
        if kind == _PAGE:
            sizes.append(struct.unpack_from(">II", data, start))
        # A page can leave out how high it is. Then the last stripe says it.
        elif kind == _END_OF_STRIPE and sizes and sizes[-1][1] in (_NOT_SAID, stripe):
            stripe = struct.unpack_from(">I", data, start)[0] + 1
            sizes[-1] = (sizes[-1][0], stripe)
        known[number] = kind
        kinds.append(kind)
    return kinds


def _part(data: bytes, at: int) -> tuple[int, int, tuple[int, ...], int, int]:
    """Number and kind of the part, the numbers of the parts that it needs, its content and its end."""
    number, flags, count = struct.unpack_from(">IBB", data, at)
    at += 5
    many = count >> 5
    if many == 7:
        many = struct.unpack_from(">I", data, at)[0] & 0x1FFF_FFFF
        at += 4 + (many + 8) // 8
    else:
        at += 1
    size, sign = (1, "B") if number <= 256 else (2, "H") if number <= 65_536 else (4, "I")
    if many > _MAX_PARTS or at + many * size > len(data):
        raise Broken
    needs = struct.unpack_from(f">{many}{sign}", data, at)
    at += many * size + (4 if flags & 64 else 1)
    length = struct.unpack_from(">I", data, at)[0]
    start = at + 4
    at = start + length
    if length == _NOT_SAID or at > len(data):
        raise Broken
    return number, flags & 63, needs, start, at
