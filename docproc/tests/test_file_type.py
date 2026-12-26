"""T-UPL-04: the type of a file comes from its content, and the size of a picture from its header."""

import io

import pytest

from docproc.file_type import JPEG, PDF, PNG, Damaged, size_of_picture, type_of
from tests.pictures import PNG_SIGN, jpeg, part, png, size_part
from tests.samples import ROOT


@pytest.mark.covers("NFR-57")
@pytest.mark.parametrize(
    ("content", "kind"),
    [
        (b"%PDF-1.7\n", PDF),
        (b"\xef\xbb\xbf\r\n%PDF-1.4", PDF),
        (b" " * 1019 + b"%PDF-", PDF),
        (b" " * 1020 + b"%PDF-", None),
        (b"%PDF", None),
        (png(1, 1), PNG),
        (jpeg(), JPEG),
        (b"", None),
        (b"MZ\x90\0" + b"%PDF-1.7", None),  # a program with another name
        (b"PK\x03\x04%PDF-1.7", None),  # a packed file
        (b"\0\0\0\x18ftypheic", None),
        (b"GIF89a", None),
        (b"II*\0", None),
        (b"<?xml version='1.0'?>", None),
        (b"<html>%PDF-1.7", None),
    ],
)
def test_the_type_comes_from_the_content(content: bytes, kind: str | None) -> None:
    assert type_of(io.BytesIO(content)) == kind


def test_a_png_has_its_size_in_the_first_part() -> None:
    assert size_of_picture(io.BytesIO(png(300, 200)), PNG) == (300, 200)


@pytest.mark.parametrize(
    "content",
    [
        jpeg(size_part(300, 200)),
        jpeg(size_part(300, 200, 0xC2)),
        # A table with a name between those of the sizes, a sign without a length, and filling bytes.
        jpeg(part(0xC4, bytes(9)), b"\xff\x01", b"\xff\xff\xff", size_part(300, 200)[1:]),
    ],
)
def test_a_jpeg_has_its_size_behind_other_parts(content: bytes) -> None:
    assert size_of_picture(io.BytesIO(content), JPEG) == (300, 200)


def test_a_real_picture() -> None:
    with (ROOT / "testdata" / "made" / "TEST-table-photo.jpg").open("rb") as file:
        assert type_of(file) == JPEG
        assert min(size_of_picture(file, JPEG)) > 500


@pytest.mark.parametrize(
    ("content", "kind"),
    [
        (PNG_SIGN, PNG),
        (png(1, 1)[:23], PNG),
        (png(0, 1), PNG),
        (png(1, 1).replace(b"IHDR", b"IDAT"), PNG),
        (jpeg(), JPEG),
        (jpeg(size_part(1, 0)), JPEG),
        (jpeg(size_part(1, 1)[:-3]), JPEG),
        (jpeg(b"\xff\xda", size_part(1, 1)), JPEG),
        (jpeg(b"\xff\xc4\0\x01", size_part(1, 1)), JPEG),
        (jpeg(b"\0", size_part(1, 1)), JPEG),
    ],
)
def test_a_bad_header_is_damage(content: bytes, kind: str) -> None:
    with pytest.raises(Damaged):
        size_of_picture(io.BytesIO(content), kind)
