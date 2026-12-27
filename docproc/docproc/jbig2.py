"""Says if a JBIG2 picture has all its parts (part 05, section 6.3). It decodes no pixel.

PDFium draws a picture that breaks white from there on, and gives no fault. Office scanners use this
form, so a broken scan would look like an empty page.
"""

import struct

from docproc.pdf_copy import Broken

# The parts that draw at once: letters, half tones, and pixels of two kinds.
_DRAWS = frozenset([6, 7, 22, 23, 38, 39, 42, 43])
_END_OF_PAGE = 49
_MAX_PARTS = 100_000
_NO_LENGTH = 0xFFFF_FFFF


def check(data: bytes, *, draws: bool = True) -> None:
    """Broken: a part is cut, or nothing draws. Without "draws" it is the shared part of pictures.

    Each part says how long it is. Wrong bytes inside of a part with the right length are not found.
    """
    at, drawn = 0, not draws
    try:
        for _ in range(_MAX_PARTS):
            if at >= len(data) - 2 and not data[at:].strip(b"\r\n"):
                break
            kind, at = _behind(data, at)
            drawn = drawn or kind in _DRAWS
            if kind == _END_OF_PAGE:
                break
        else:
            raise Broken
    except struct.error as error:
        raise Broken from error
    if not drawn:
        raise Broken


def _behind(data: bytes, at: int) -> tuple[int, int]:
    """The kind of the part here, and the place behind it."""
    number, flags, count = struct.unpack_from(">IBB", data, at)
    at += 5
    if count >> 5 == 7:
        many = struct.unpack_from(">I", data, at)[0] & 0x1FFF_FFFF
        at += 4 + (many + 8) // 8
    else:
        many = count >> 5
        at += 1
    at += many * (1 if number <= 256 else 2 if number <= 65_536 else 4)
    at += 4 if flags & 64 else 1
    length = struct.unpack_from(">I", data, at)[0]
    at += 4 + length
    if length == _NO_LENGTH or at > len(data):
        raise Broken
    return flags & 63, at
