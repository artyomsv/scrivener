"""T-DOC-18: a fax picture has exactly the rows that the PDF says, and each row reaches its last column."""

import io
import time
from typing import Any

import pytest
from PIL import Image, ImageDraw

from docproc import fax
from docproc.pdf_copy import Broken
from tests.test_page_image import saved

# The name of the packing in a TIFF file, its options there (292), and /K.
KINDS: dict[str, tuple[str, int, int]] = {
    "each row from the one above": ("group4", 0, -1),
    "each row alone": ("group3", 0, 0),
    "each row alone, filled with zeros": ("group3", 4, 0),
    "some rows alone": ("group3", 1, 4),
}


def packed(picture: Image.Image, kind: str) -> bytes:
    name, options, _ = KINDS[kind]
    words = {278: picture.height} | ({} if name == "group4" else {292: options})
    tiff = saved(picture, "TIFF", compression=name, tiffinfo=words)
    with Image.open(io.BytesIO(tiff)) as one:
        tags: Any = vars(one)["tag_v2"]
        assert len(tags[273]) == 1
        return tiff[tags[273][0] :][: tags[279][0]]


def is_whole(data: bytes, width: int, rows: int, kind: int) -> bool:
    try:
        fax.check(data, width, rows, kind, is_aligned=False)
    except Broken:
        return False
    return True


def boxes(width: int, height: int) -> Image.Image:
    """Boxes of many sizes, also with a side of one pixel."""
    picture = Image.new("1", (width, height), 1)
    pen = ImageDraw.Draw(picture)
    for at in range(300):
        x, y = at * 7_919 % width, at * 104_729 % height
        pen.rectangle((x, y, x + at * 31 % 90, y + at * 17 % 9), fill=at % 3 // 2)
    return picture


PICTURES = {
    "boxes": boxes(400, 300),
    "one column": Image.new("1", (1, 7)),
    "wide": boxes(5_300, 40),  # its runs are longer than the largest code
    "white": Image.new("1", (63, 9), 1),
    "noise": Image.frombytes("1", (200, 90), bytes(at * at * 7 % 251 for at in range(25 * 90))),
}


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("kind", KINDS)
@pytest.mark.parametrize("name", PICTURES)
def test_the_rows_of_a_fax_are_counted(name: str, kind: str) -> None:
    picture, way = PICTURES[name], KINDS[kind][2]
    width, height = picture.size
    data = packed(picture, kind)

    assert is_whole(data, width, height, way)
    assert is_whole(data + b"\0\r\n", width, height, way)
    for rows in (height - 1, height + 1):
        assert not is_whole(data, width, rows, way)
    for at in range(0, len(data) - 3, max(len(data) // 20, 1)):
        assert not is_whole(data[:at], width, height, way)
    if name not in ("white", "one column"):  # one bit stands for a whole row there
        assert not is_whole(data, width + 1, height, way)
        assert not is_whole(data, width, height, 0 if way < 0 else -1)


@pytest.mark.covers("FR-22")
def test_wrong_bytes_inside_of_a_fax_are_found() -> None:
    """Not each of them: some give another picture with as many rows."""
    data = packed(PICTURES["boxes"], "each row from the one above")
    places = range(9, len(data) - 9, 37)
    found = [
        not is_whole(data[:at] + bytes([data[at] ^ 255]) + data[at + 1 :], 400, 300, -1)
        for at in places
    ]
    assert sum(found) > 0.9 * len(found)


@pytest.mark.covers("FR-22")
def test_a_fax_without_the_sign_for_its_end_is_good() -> None:
    data = packed(PICTURES["boxes"], "each row from the one above")
    bits = f"{int.from_bytes(data):0{len(data) * 8}b}"
    end = bits.rindex("000000000001000000000001")
    short = bits[:end].ljust(-(-end // 8) * 8, "0")
    assert is_whole(int(short, 2).to_bytes(len(short) // 8), 400, 300, -1)


@pytest.mark.covers("FR-22")
def test_rows_that_begin_with_a_new_byte() -> None:
    white = b"\x80"  # one bit for a row like the one above, and seven empty ones
    fax.check(white * 9, 400, 9, -1, is_aligned=True)
    with pytest.raises(Broken):
        fax.check(white * 9, 400, 9, -1, is_aligned=False)


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize("kind", [-1, 0, 4])
@pytest.mark.parametrize(
    "data", [b"", bytes(5_000_000), b"\xff" * 99, b"\0\x10" * 9_999, b"\x26" * 999]
)
def test_a_hostile_fax_ends_in_time(data: bytes, kind: int) -> None:
    begin = time.monotonic()
    assert not is_whole(data, 400, 1_000, kind)
    assert time.monotonic() - begin < 5
