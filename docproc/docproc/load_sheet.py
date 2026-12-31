"""Looks at each picture and font of a page before PDFium draws it (part 05, section 6.3).

All come together on one test page, only in memory. PDFium must load each of them once, also when
the page draws it a thousand times. It fills what a broken picture lacks, and in a mask this is
white. So our code also sees if all rows of a picture are there.
"""

import io
import re
import struct
from collections.abc import Callable, Iterator
from typing import Any

from PIL import Image
from pypdfium2 import PdfDocument, PdfPage
from pypdfium2 import raw as pdfium

from docproc import jbig2
from docproc.pdf_copy import FLATE, MAX_CONTENT, Broken, PdfCopy, Ref, Value, check_inflated

# L82: what the memory of the worker carries. JPEG 2000 needs far more for each pixel.
MAX_PIXELS = 300_000_000
MAX_PIXELS_JPX = 75_000_000
_JPEG = (b"/DCTDecode", b"/DCT")
_FAX = (b"/CCITTFaxDecode", b"/CCF")
_LZW = (b"/LZWDecode", b"/LZW")
_START_OF_JPX = b"\xff\x4f\xff\x51"
_MAX_BOXES = 1_000
# The sign for the end of a line. No other bits of a fax look like it, and two of them end the page.
_END_OF_LINE = "0" * 11 + "1"
_END_OF_FAX = re.compile(r"0{11}1[01]?0{11,}1")
_STEP = 65_536
_COLOURS = {
    b"/DeviceGray": 1,
    b"/CalGray": 1,
    b"/Indexed": 1,
    b"/Separation": 1,
    b"/DeviceRGB": 3,
    b"/CalRGB": 3,
    b"/Lab": 3,
    b"/DeviceCMYK": 4,
}


def check(copy: PdfCopy, pictures: list[Ref], fonts: dict[bytes, bool]) -> None:
    """Broken: PDFium cannot load one of them. "fonts" says for each font if it names a file."""
    if not pictures and not fonts:
        return
    # This page is only in the memory of this worker. No picture, number or file has it.
    document = PdfDocument(_with_test_page(copy, pictures, list(fonts)))
    sheet = document[0]
    if pdfium.FPDFPage_CountObjects(sheet) != len(pictures) + len(fonts):
        raise Broken
    for at, number in enumerate(pictures):
        picture = pdfium.FPDFPage_GetObject(sheet, at)
        words = copy.words(number)
        data, last = copy.packed(number, MAX_CONTENT)
        _check_size(copy, words, data, last)
        if last in _JPEG or last == b"/JPXDecode":
            data = b""  # PDFium needs the memory now.
        if _is_lost(picture):
            raise Broken
        _check_rows(copy, words, data, last, picture)
    for at, has_file in enumerate(fonts.values(), len(pictures)):
        font = pdfium.FPDFTextObj_GetFont(pdfium.FPDFPage_GetObject(sheet, at))
        # PDFium takes another font for one whose file it cannot read. Then letters are wrong.
        if has_file and pdfium.FPDFFont_GetIsEmbedded(font) != 1:
            raise Broken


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
    sizes = [(copy.number(words.get(b"/Width")), copy.number(words.get(b"/Height")))]
    if last in _JPEG:
        sizes.append(_size_of_jpeg(data))
    elif last == b"/JPXDecode":
        sizes.append(_size_of_jpx(data))
    most = MAX_PIXELS_JPX if last == b"/JPXDecode" else MAX_PIXELS
    if max(width * height for width, height in sizes) > most:
        raise Broken


def _check_rows(
    copy: PdfCopy, words: dict[bytes, Value], data: bytes, last: Value, picture: Any
) -> None:
    """Broken: PDFium has loaded the picture, but a part of it is missing."""
    if last == b"/JBIG2Decode":
        shared = [
            copy.unpacked(copy.words(one)[b"/JBIG2Globals"], MAX_CONTENT)
            for one in copy.items(words.get(b"/DecodeParms"))
            if b"/JBIG2Globals" in copy.words(one)
        ]
        jbig2.check(data, *shared[:1])
    elif last in _FAX:
        _check_fax(data, copy.number(words.get(b"/Height")))
    elif last in FLATE:
        check_inflated(data, _packed_size(copy, words, _size(copy, words)))
    elif last is None or last in _LZW:
        there = _unpacked_size(picture) if last else len(data)
        if there < _size(copy, words):
            raise Broken


def _unpacked_size(picture: Any) -> int:
    """For a form that is rare and old: PDFium unpacks all that it can, and says how much this is."""
    size: int = pdfium.FPDFImageObj_GetImageDataDecoded(picture, None, 0)
    return size


def _check_fax(data: bytes, rows: int) -> None:
    """It ends with its sign, or has a sign for each row. Rows without any sign cannot be counted."""
    if _END_OF_FAX.search(_bits(data.rstrip(b"\0\r\n")[-64:])):
        return
    rest = ""
    for at in range(0, len(data), _STEP):
        bits = rest + _bits(data[at : at + _STEP])
        rows -= bits.count(_END_OF_LINE)
        rest = bits[len(bits.rstrip("0")) :][-11:]
    if rows > 0:
        raise Broken


def _bits(data: bytes) -> str:
    return f"{int.from_bytes(data):0{len(data) * 8}b}" if data else ""


def _row(copy: PdfCopy, words: dict[bytes, Value]) -> int:
    """Bytes of one row of pixels."""
    if copy.get(words.get(b"/ImageMask")) == b"true":
        bits = 1
    else:
        bits = copy.number(words.get(b"/BitsPerComponent")) * _colours(copy, words)
    return (copy.number(words.get(b"/Width")) * bits + 7) // 8


def _size(copy: PdfCopy, words: dict[bytes, Value]) -> int:
    return copy.number(words.get(b"/Height")) * _row(copy, words)


def _colours(copy: PdfCopy, words: dict[bytes, Value]) -> int:
    space = copy.items(words.get(b"/ColorSpace")) or [b"/DeviceGray"]
    kind = copy.get(space[0])
    if kind == b"/ICCBased" and len(space) > 1:
        return copy.number(copy.words(space[1]).get(b"/N"))
    if kind == b"/DeviceN" and len(space) > 1:
        return len(copy.items(space[1]))
    if not isinstance(kind, bytes) or kind not in _COLOURS:
        raise Broken
    return _COLOURS[kind]


def _packed_size(copy: PdfCopy, words: dict[bytes, Value], size: int) -> int:
    """With a predictor of PNG, each row has one byte more."""
    parms = copy.words((copy.items(words.get(b"/DecodeParms")) or [None])[-1])
    if copy.number(parms.get(b"/Predictor", b"1")) < 10:
        return size
    bits = copy.number(parms.get(b"/Colors", b"1")) * copy.number(
        parms.get(b"/BitsPerComponent", b"8")
    )
    row = (copy.number(parms.get(b"/Columns", b"1")) * bits + 7) // 8
    if not row:
        raise Broken
    return size + -(-size // row)


def _size_of_jpeg(data: bytes) -> tuple[int, int]:
    start = data.find(b"\xff\xd8")  # Some programs write other bytes before it.
    try:
        with Image.open(io.BytesIO(data[max(start, 0) :]), formats=["JPEG"]) as picture:
            return picture.size
    except Exception as error:  # Pillow has many words for a bad head.
        raise Broken from error


def _size_of_jpx(data: bytes) -> tuple[int, int]:
    at = _start_of_jpx(data)
    if data[at : at + 4] != _START_OF_JPX or len(data) < at + 24:
        raise Broken
    right, below, left, above = struct.unpack_from(">IIII", data, at + 8)
    return right - left, below - above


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
