"""Looks at each picture and font of a page before PDFium draws it (part 05, section 6.3).

All come together on one test page, only in memory. PDFium must load each of them once, also when
the page draws it a thousand times. It fills what a broken picture lacks, and in a mask this is
white. So our code also sees if all rows of a picture are there.
"""

import io
import struct
from collections import Counter
from collections.abc import Callable, Iterator
from contextlib import contextmanager
from typing import Any

from PIL import Image
from pypdfium2 import PdfDocument, PdfPage
from pypdfium2 import raw as pdfium

from docproc import fax, jbig2, pdf_shapes
from docproc.pdf_copy import (
    FLATE,
    MAX_CONTENT,
    Broken,
    BrokenPicture,
    PdfCopy,
    Ref,
    Value,
    check_inflated,
)

# L82: what the memory of the worker carries. JPEG 2000 needs far more for each pixel.
MAX_PIXELS = 300_000_000
MAX_PIXELS_JPX = 75_000_000
_JPEG = (b"/DCTDecode", b"/DCT")
_FAX = (b"/CCITTFaxDecode", b"/CCF")
_BLACK_AND_WHITE = (*_FAX, b"/JBIG2Decode")
_OLD = (b"/LZWDecode", b"/LZW", b"/RunLengthDecode", b"/RL")
# These can stand before another packing.
_FIRST = (b"/ASCII85Decode", b"/A85", b"/ASCIIHexDecode", b"/AHx", *FLATE)
_KNOWN = frozenset([*_FIRST, *_JPEG, *_BLACK_AND_WHITE, *_OLD, b"/JPXDecode"])
_START_OF_JPX = b"\xff\x4f\xff\x51"
_MAX_BOXES = 1_000
_PART_OF_JPX, _END_OF_JPX = b"\xff\x90", b"\xff\xd9"
# Some programs write a few bytes more than the last row has.
_MORE_BYTES = 4


def check(copy: PdfCopy, pictures: list[Ref], fonts: dict[bytes, bool]) -> set[Ref]:
    """Gives the pictures whose pixels break. Broken: a fault of another kind, or a font is lost.

    "fonts" says for each font if it names a file.
    """
    broken: set[Ref] = set()
    if not pictures and not fonts:
        return broken
    # This page is only in the memory of this worker. No picture, number or file has it.
    document = PdfDocument(_with_test_page(copy, pictures, list(fonts)))
    sheet = document[0]
    if pdfium.FPDFPage_CountObjects(sheet) != len(pictures) + len(fonts):
        raise Broken
    for at, number in enumerate(pictures):
        try:
            _check_picture(copy, number, pdfium.FPDFPage_GetObject(sheet, at))
        except BrokenPicture:
            broken.add(number)
    for at, has_file in enumerate(fonts.values(), len(pictures)):
        font = pdfium.FPDFTextObj_GetFont(pdfium.FPDFPage_GetObject(sheet, at))
        # PDFium takes another font for one whose file it cannot read. Then letters are wrong.
        if has_file and pdfium.FPDFFont_GetIsEmbedded(font) != 1:
            raise Broken
    return broken


def _check_picture(copy: PdfCopy, number: Ref, picture: Any) -> None:
    words = copy.words(number)
    filters = copy.filters(words)
    if not _KNOWN.issuperset(filters) or any(one not in _FIRST for one in filters[:-1]):
        raise Broken
    with _pixels():
        data, last = copy.packed(number, MAX_CONTENT)
    _check_size(copy, words, data, last)
    if last in _JPEG or last == b"/JPXDecode":
        data = b""  # PDFium needs the memory now.
    if _is_lost(picture):
        raise BrokenPicture
    _check_rows(copy, words, data, last, picture)


@contextmanager
def _pixels() -> Iterator[None]:
    """What is inside reads only the pixels. So a fault there is one of this picture alone."""
    try:
        yield
    except Broken as error:
        raise BrokenPicture from error


def _with_test_page(copy: PdfCopy, pictures: list[Ref], fonts: list[bytes]) -> bytes:
    """The copy with one more list of pages behind it, which counts instead of the first one."""
    first = copy.free
    names = b" ".join(b"/I%d %d 0 R" % (one, one) for one in pictures)
    letters = b" ".join(b"/F%d %s" % one for one in enumerate(fonts))
    draw = b" ".join(b"/I%d Do" % one for one in pictures)
    # Each font alone: PDFium takes the font before it for one that it cannot load.
    draw += b"".join(b" q BT /F%d 1 Tf <0020> Tj ET Q" % at for at in range(len(fonts)))
    file = bytearray(copy.content + b"\n")
    rows = b""
    for number, words in enumerate(
        (
            b"<< /Type /Catalog /Pages %d 0 R >>" % (first + 1),
            b"<< /Type /Pages /Count 1 /Kids [%d 0 R] >>" % (first + 2),
            b"<< /Type /Page /Parent %d 0 R /MediaBox [0 0 9 9] /Contents %d 0 R"
            b" /Resources << /XObject << %s >> /Font << %s >> >> >>"
            % (first + 1, first + 3, names, letters),
            b"<< /Length %d >>\nstream\n%s\nendstream" % (len(draw), draw),
        ),
        first,
    ):
        rows += b"%010d 00000 n \n" % len(file)
        file += b"%d 0 obj\n%s\nendobj\n" % (number, words)
    table = len(file)
    file += (
        b"xref\n%d 4\n%strailer\n<< /Size %d /Root %d 0 R /Prev %d >>\nstartxref\n%d\n%%%%EOF\n"
        % (first, rows, first + 4, first, copy.table, table)
    )
    return bytes(file)


def _check_size(copy: PdfCopy, words: dict[bytes, Value], data: bytes, last: Value) -> None:
    """What the packed picture says about itself, before PDFium takes memory for its pixels."""
    _check_colours(copy, words, last)
    size, colours = _width_and_height(copy, words), None
    if last in _JPEG:
        with _pixels():
            own, colours = _size_of_jpeg(data)
    else:
        with _pixels():
            own = _size_of_jpx(data) if last == b"/JPXDecode" else size
        if last == b"/JPXDecode":
            _check_colours_of_jpx(copy, words, _depths_of_jpx(data))
    most = MAX_PIXELS_JPX if last == b"/JPXDecode" else MAX_PIXELS
    # PDFium cuts a picture that is larger than the PDF says, and stretches the rest over its place.
    if own != size or size[0] * size[1] > most:
        raise Broken
    if colours is not None and colours != _colours(copy, words):
        raise Broken


def _check_colours(copy: PdfCopy, words: dict[bytes, Value], last: Value) -> None:
    """Each colour has its bits and its two limits."""
    is_mask, is_jpx = copy.get(words.get(b"/ImageMask")) == b"true", last == b"/JPXDecode"
    bits = copy.get(words.get(b"/BitsPerComponent"))
    good = b"1" if is_mask or last in _BLACK_AND_WHITE else b"8" if last in _JPEG else bits
    if bits not in (None, good) or not (b"/ColorSpace" in words or is_mask or is_jpx):
        raise Broken
    limits = [words[name] for name in (b"/Decode", b"/Mask") if name in words]
    lists = [one for one in map(copy.get, limits) if isinstance(one, list)]
    if lists and {len(one) for one in lists} != {2 * _colours(copy, words)}:
        raise Broken
    # PDFium hides other pixels than it should when a pixel of several colours is that small.
    has_hidden_colour = isinstance(copy.get(words.get(b"/Mask")), list)
    if has_hidden_colour and bits in (b"1", b"2") and _colours(copy, words) > 1:
        raise Broken


def needs_its_bits(copy: PdfCopy, words: dict[bytes, Value]) -> bool:
    """A JPEG 2000 that does not say "8 bits". PDFium draws it white or black when a colour changes."""
    is_jpx = copy.filters(words)[-1:] == [b"/JPXDecode"]
    return is_jpx and copy.get(words.get(b"/BitsPerComponent")) != b"8"


def _check_colours_of_jpx(copy: PdfCopy, words: dict[bytes, Value], depths: bytes) -> None:
    """PDFium makes 8 bits of each colour, but counts with the bits that the PDF says.

    So as soon as a colour is changed, the PDF must say 8. "depths" has the bits of each channel.
    """
    if copy.get(words.get(b"/ImageMask")) == b"true":
        raise Broken
    # One more channel says what is see-through. PDFium reads it only behind three colours.
    if copy.get(words.get(b"/SMaskInData")) == b"1" and len(depths) != 4:
        raise Broken
    limits = [copy.decimal(one) for one in copy.items(words.get(b"/Decode"))]
    is_turned = any(one != at % 2 for at, one in enumerate(limits))
    if b"/ColorSpace" not in words:
        return  # Then it also has no limits: _check_colours has seen it.
    many = _colours(copy, words)
    space = copy.get(copy.items(words[b"/ColorSpace"])[0])
    # It does not turn three colours.
    if len(depths) not in (many, many + 1) or (is_turned and many != 1):
        raise Broken
    has_hidden_colour = isinstance(copy.get(words.get(b"/Mask")), list)
    own, good = depths[0] + 1, 8
    # A place in a table and the limits of a hidden colour count in the bits of the picture.
    if has_hidden_colour and own != good:
        raise Broken
    if space == b"/Indexed":
        good = own
    is_changed = is_turned or has_hidden_colour or (many == 1 and space != b"/DeviceGray")
    is_right = good <= 8 and copy.get(words.get(b"/BitsPerComponent")) == b"%d" % good
    if is_changed and not is_right:
        raise Broken


def _check_rows(
    copy: PdfCopy, words: dict[bytes, Value], data: bytes, last: Value, picture: Any
) -> None:
    """Broken: PDFium has loaded the picture, but a part of it is missing."""
    if last == b"/JBIG2Decode":
        shared = _packing(copy, words).get(b"/JBIG2Globals")
        size = _width_and_height(copy, words)
        with _pixels():
            common = b"" if shared is None else copy.unpacked(shared, MAX_CONTENT)
            jbig2.check(data, size, common)
    elif last in _FAX:
        _check_fax(copy, words, data)
    elif last in FLATE:
        sizes = _packed_size(copy, words)
        with _pixels():
            check_inflated(data, *sizes)
    elif last is None or last in _OLD:
        row, rows = _row(copy, words), copy.number(words.get(b"/Height"))
        there = _unpacked_size(picture) if last else len(data)
        if last:
            _check_predictor(copy, words)
        if not row * rows <= there <= row * rows + min(row - 1, _MORE_BYTES):
            raise BrokenPicture


def _unpacked_size(picture: Any) -> int:
    """For a form that is rare and old: PDFium unpacks all that it can, and says how much this is."""
    size: int = pdfium.FPDFImageObj_GetImageDataDecoded(picture, None, 0)
    return size


def _check_fax(copy: PdfCopy, words: dict[bytes, Value], data: bytes) -> None:
    packing, (width, height) = _packing(copy, words), _width_and_height(copy, words)
    columns = copy.number(packing.get(b"/Columns", b"1728"))
    rows = copy.number(packing.get(b"/Rows", b"0"))
    if columns != width or rows not in (0, height):
        raise Broken
    kind = int(copy.decimal(packing.get(b"/K")))
    is_aligned = copy.get(packing.get(b"/EncodedByteAlign")) == b"true"
    with _pixels():
        fax.check(data, width, height, kind, is_aligned=is_aligned)


def _packing(copy: PdfCopy, words: dict[bytes, Value]) -> dict[bytes, Value]:
    """What the PDF says about the last filter."""
    return (copy.packings(words) or [{}])[-1]


def _width_and_height(copy: PdfCopy, words: dict[bytes, Value]) -> tuple[int, int]:
    return copy.number(words.get(b"/Width")), copy.number(words.get(b"/Height"))


def _row(copy: PdfCopy, words: dict[bytes, Value]) -> int:
    """Bytes of one row of pixels."""
    if copy.get(words.get(b"/ImageMask")) == b"true":
        bits = 1
    else:
        bits = copy.number(words.get(b"/BitsPerComponent")) * _colours(copy, words)
    return (copy.number(words.get(b"/Width")) * bits + 7) // 8


def _colours(copy: PdfCopy, words: dict[bytes, Value]) -> int:
    if copy.get(words.get(b"/ImageMask")) == b"true":
        return 1
    return pdf_shapes.colours(copy, words.get(b"/ColorSpace"))


def _packed_size(copy: PdfCopy, words: dict[bytes, Value]) -> tuple[int, int]:
    """Bytes of a picture that is packed with Deflate, and how many more are still no row."""
    row, rows = _row(copy, words), copy.number(words.get(b"/Height"))
    row += _check_predictor(copy, words) >= 10  # one of PNG has one byte more in each row
    return row * rows, min(row - 1, _MORE_BYTES)


def _check_predictor(copy: PdfCopy, words: dict[bytes, Value]) -> int:
    """Its number. Broken: PDFium would mix up the pixels of the whole picture."""
    packing = _packing(copy, words)
    ahead = copy.number(packing.get(b"/Predictor", b"1"))
    if ahead > 1:
        width, colours, bits = (
            copy.number(packing.get(name, usual))
            for name, usual in (
                (b"/Columns", b"1"),
                (b"/Colors", b"1"),
                (b"/BitsPerComponent", b"8"),
            )
        )
        # PDFium reads a predictor of TIFF only with these bits.
        if ahead == 2 and bits not in (1, 8, 16):
            raise Broken
        if (width * colours * bits + 7) // 8 != _row(copy, words):
            raise Broken
    return ahead


def _size_of_jpeg(data: bytes) -> tuple[tuple[int, int], int]:
    """Also how many colours it has. Broken: PDFium draws the part behind a cut grey."""
    # No other byte of a picture looks like the sign for the end. A small one can stand before it.
    if data.rfind(b"\xff\xd9") < data.rfind(b"\xff\xda"):
        raise Broken
    start = data.find(b"\xff\xd8")  # Some programs write other bytes before it.
    try:
        with Image.open(io.BytesIO(data[max(start, 0) :]), formats=["JPEG"]) as picture:
            return picture.size, len(picture.getbands())
    except Exception as error:  # Pillow has many words for a bad head.
        raise Broken from error


def _size_of_jpx(data: bytes) -> tuple[int, int]:
    """Broken: a part of it is missing. PDFium draws the place of a missing tile white or grey."""
    at = _start_of_jpx(data)
    try:
        right, below, left, above, wide, high, x, y = struct.unpack_from(">8I", data, at + 8)
        if data[at : at + 4] != _START_OF_JPX or not wide or not high:
            raise Broken
        tiles = -(-(right - x) // wide) * -(-(below - y) // high)
        parts, said = _parts_of_jpx(data, at + 2)
    except struct.error as error:
        raise Broken from error
    # Each tile is there. It can say how many parts it has.
    if len(parts) != tiles or any(parts[tile] != many for tile, many in said.items()):
        raise Broken
    return right - left, below - above


def _depths_of_jpx(data: bytes) -> bytes:
    """One byte for each channel: its bits less one."""
    at = _start_of_jpx(data) + 40
    return data[at + 2 :][: 3 * int.from_bytes(data[at : at + 2]) : 3]


def _parts_of_jpx(data: bytes, at: int) -> tuple[Counter[int], dict[int, int]]:
    """How many parts each tile has, and how many it should have."""
    parts: Counter[int] = Counter()
    said: dict[int, int] = {}
    while data[at : at + 2] != _END_OF_JPX:
        if data[at : at + 2] == _PART_OF_JPX:
            tile, length, _, many = struct.unpack_from(">HIBB", data, at + 4)
            parts[tile] += 1
            if many:
                said[tile] = many
            # Without a length it is the last part.
            length = length or len(data.rstrip(b"\0\r\n")) - 2 - at
            if length < 12:
                raise Broken
            at += length
        else:
            at += 2 + struct.unpack_from(">H", data, at + 2)[0]
    return parts, said


def _start_of_jpx(data: bytes) -> int:
    """The pixels are alone, or in one of several boxes. Another box can hold a false head."""
    if data.startswith(_START_OF_JPX):
        return 0
    at = 0
    for _ in range(_MAX_BOXES):
        size, kind, head = int.from_bytes(data[at : at + 4]), data[at + 4 : at + 8], 8
        if size == 1:
            size, head = int.from_bytes(data[at + 8 : at + 16]), 16
        if kind == b"jp2c":
            return at + head
        if size < head:
            break
        at += size
    raise Broken


def has_lost_picture(sheet: PdfPage) -> bool:
    """A picture that PDFium cannot load. It leaves it out without a fault.

    So a scan would look like a white page, and nobody could see that the paper is not shown.
    """
    if any(map(_is_lost, _parts(sheet, pdfium.FPDFPage_CountObjects, pdfium.FPDFPage_GetObject))):
        return True
    for at in range(pdfium.FPDFPage_GetAnnotCount(sheet)):
        note = pdfium.FPDFPage_GetAnnot(sheet, at)
        if not note:
            continue
        try:
            parts = _parts(note, pdfium.FPDFAnnot_GetObjectCount, pdfium.FPDFAnnot_GetObject)
            if any(map(_is_lost, parts)):
                return True
        finally:
            pdfium.FPDFPage_CloseAnnot(note)
    return False


def _parts(
    whole: Any, count: Callable[[Any], int], part: Callable[[Any, int], Any]
) -> Iterator[Any]:
    return (part(whole, at) for at in range(count(whole)))


def _is_lost(part: Any) -> bool:
    kind = pdfium.FPDFPageObj_GetType(part)
    if kind == pdfium.FPDF_PAGEOBJ_FORM:
        inner = _parts(part, pdfium.FPDFFormObj_CountObjects, pdfium.FPDFFormObj_GetObject)
        return any(map(_is_lost, inner))
    if kind != pdfium.FPDF_PAGEOBJ_IMAGE:
        return False
    pixels = pdfium.FPDFImageObj_GetBitmap(part)
    if not pixels:
        return True
    pdfium.FPDFBitmap_Destroy(pixels)
    return False
