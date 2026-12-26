"""The real type of a file from its content (part 05, section 5). Name and given type do not count."""

import re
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


MAX_IMAGE_BYTES = 2_000_000  # of the picture of a page (L19)
# What a picture may hold when it has only pixels.
_PNG_PARTS = frozenset([b"IHDR", b"IDAT", b"IEND"])
_JPEG_PARTS = frozenset([0xC0, 0xC4, 0xDA, 0xDB, 0xE0])
_JFIF = 16  # the length of the first part when it has no small picture of its own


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


def has_only_pixels(file: BinaryIO, kind: str) -> bool:
    """False: it has a text, a place, a camera, a profile, another picture, or bytes behind its end."""
    file.seek(0)
    try:
        _look_at_png(file) if kind == PNG else _look_at_jpeg(file)
    except Damaged:
        return False
    return not file.read(1)


def _look_at_png(file: BinaryIO) -> None:
    if _exactly(file, len(_PNG)) != _PNG:
        raise Damaged
    name = b""
    while name != b"IEND":
        length = int.from_bytes(_exactly(file, 4), "big")
        name = _exactly(file, 4)
        if name not in _PNG_PARTS or (name == b"IEND" and length):
            raise Damaged
        _exactly(file, length + 4)  # with its check sum


def _look_at_jpeg(file: BinaryIO) -> None:
    """All parts, and then the pixels. In them, only a zero or a new start can follow FF."""
    if _exactly(file, 2) != _JPEG[:2]:
        raise Damaged
    name = 0
    while name != 0xDA:
        mark, name = _exactly(file, 2)
        length = int.from_bytes(_exactly(file, 2), "big")
        if (
            mark != 0xFF
            or name not in _JPEG_PARTS
            or length < 2
            or (name == 0xE0 and length != _JFIF)
        ):
            raise Damaged
        _exactly(file, length - 2)
    pixels = file.read()
    if not re.fullmatch(rb"(?:[^\xff]|\xff[\x00\xd0-\xd7])*+\xff\xd9", pixels):
        raise Damaged
