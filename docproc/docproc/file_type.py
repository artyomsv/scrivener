"""The real type of a file from its content (part 05, section 5). Name and given type do not count."""

from typing import BinaryIO

PDF, JPEG, PNG = "application/pdf", "image/jpeg", "image/png"

# 5,000 mm in points. PDFium keeps a size in 32 bits, so it is a little more than the file says.
MAX_SIDE_OF_PDF = 5000 / 25.4 * 72 + 0.01

_HEAD = 1024
# What some programs write before a PDF.
_BEFORE_A_PDF = b"\xef\xbb\xbf \t\r\n\f\0"
_PNG = b"\x89PNG\r\n\x1a\n"
_JPEG = b"\xff\xd8\xff"
# The parts of a JPEG that have its size. C4, C8 and CC are other tables.
_SIZE_OF_A_JPEG = frozenset(range(0xC0, 0xD0)) - {0xC4, 0xC8, 0xCC}
# Parts without a length, and the two after which no size can come.
_NO_LENGTH = frozenset([0x01, *range(0xD0, 0xD8)])
_TOO_LATE = frozenset([0xD9, 0xDA])


class Damaged(Exception):
    """The header of the file breaks the rules of its type."""


def type_of(file: BinaryIO) -> str | None:
    """None: a type that nobody may import."""
    file.seek(0)
    head = file.read(_HEAD)
    if head.startswith(_PNG):
        return PNG
    if head.startswith(_JPEG):
        return JPEG
    return PDF if head.lstrip(_BEFORE_A_PDF).startswith(b"%PDF-") else None


def size_of_picture(file: BinaryIO, kind: str) -> tuple[int, int]:
    """Width and height in pixels, from the header. Nothing is unpacked."""
    file.seek(0)
    width, height = _size_of_png(file) if kind == PNG else _size_of_jpeg(file)
    if not width or not height:
        raise Damaged
    return width, height


def _size_of_png(file: BinaryIO) -> tuple[int, int]:
    head = _exactly(file, 24)
    if head[8:16] != b"\0\0\0\x0dIHDR":
        raise Damaged
    return int.from_bytes(head[16:20], "big"), int.from_bytes(head[20:24], "big")


def _size_of_jpeg(file: BinaryIO) -> tuple[int, int]:
    file.seek(2)
    while True:
        if _exactly(file, 1) != b"\xff":
            raise Damaged
        # More bytes with this value can stand before the name of a part.
        while (name := _exactly(file, 1)[0]) == 0xFF:
            pass
        if name in _TOO_LATE:
            raise Damaged
        if name in _NO_LENGTH:
            continue
        length = int.from_bytes(_exactly(file, 2), "big")
        if length < 2:
            raise Damaged
        if name in _SIZE_OF_A_JPEG:
            size = _exactly(file, 5)
            return int.from_bytes(size[3:5], "big"), int.from_bytes(size[1:3], "big")
        file.seek(length - 2, 1)


def _exactly(file: BinaryIO, count: int) -> bytes:
    data = file.read(count)
    if len(data) != count:
        raise Damaged
    return data
