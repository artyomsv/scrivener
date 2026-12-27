"""Finds what a page of a PDF should show, but PDFium leaves out without a word (part 05, 6.3).

A scan would then look like a white page, and nobody could see that the paper is not shown. PDFium
writes a copy of the file, and this follows the names that the page really uses: its content, forms,
notes, patterns, masks and letters. All pictures come together on one test page. PDFium must load
each of them once, also when the page draws it a thousand times.
"""

import ctypes
import io
import struct
from collections.abc import Callable, Iterator
from typing import Any

from PIL import Image
from pypdfium2 import PdfDocument, PdfPage
from pypdfium2 import raw as pdfium

from docproc import jbig2
from docproc.pdf_copy import Broken, PdfCopy, Ref, Value, names_in

# Bytes of all content of one page. The largest one of 845 public pages has 3.4 MB.
MAX_CONTENT = 64_000_000
MAX_PARTS = 20_000
# L82: what the memory of the worker carries. JPEG 2000 needs far more for each pixel.
MAX_PIXELS = 300_000_000
MAX_PIXELS_JPX = 75_000_000
_HEAD_OF_JPX = b"\xff\x4f\xff\x51"


def check(document: PdfDocument, page: int) -> None:
    """Broken: a part of this page would be missing in its picture. Pages count from 0."""
    file = io.BytesIO()
    document.save(file, flags=pdfium.FPDF_REMOVE_SECURITY)
    copy = PdfCopy(file.getvalue())
    file.close()
    parts = _Parts(copy, page, len(document))
    _load_each(copy, list(parts.pictures))
    # A picture that is written into the content has no object, so it is not on the test page.
    if parts.has_inner_pictures and _has_lost_picture(document[page]):
        raise Broken


class _Parts:
    """Follows the page without recursion. "pictures" holds each picture once, also the masks."""

    def __init__(self, copy: PdfCopy, page: int, pages: int) -> None:
        self.pictures: dict[Ref, None] = {}
        self.has_inner_pictures = False
        self._copy = copy
        self._room = MAX_CONTENT
        self._seen: set[Value] = set()
        self._todo: list[tuple[bytes, Value]] = []
        self._page(*self._leaf(page, pages))
        for _ in range(MAX_PARTS):
            if not self._todo:
                return
            self._follow(*self._todo.pop())
        raise Broken

    def _leaf(self, page: int, pages: int) -> tuple[dict[bytes, Value], Value]:
        """The page and its resources. It can have them from the list above it."""
        found: list[tuple[dict[bytes, Value], Value]] = []
        todo: list[tuple[Value, Value]] = [
            (self._copy.words(self._copy.end.get(b"/Root")).get(b"/Pages"), None)
        ]
        for _ in range(MAX_PARTS + pages):
            if not todo:
                break
            one, resources = todo.pop()
            words = self._copy.words(one)
            resources = words.get(b"/Resources", resources)
            if b"/Kids" in words:
                kids = self._copy.items(words[b"/Kids"])
                todo += [(kid, resources) for kid in reversed(kids)]
            elif words:
                found.append((words, resources))
        # Else PDFium counts in another way, and this would be another page.
        if todo or len(found) != pages:
            raise Broken
        return found[page]

    def _page(self, words: dict[bytes, Value], resources: Value) -> None:
        if b"/Contents" in words and self._copy.get(words[b"/Contents"]) is None:
            raise Broken
        content = [self._content(one) for one in self._copy.items(words.get(b"/Contents"))]
        self._todo.append((b"\n".join(content), resources))
        for note in self._copy.items(words.get(b"/Annots")):
            looks = self._copy.words(self._copy.words(note).get(b"/AP"))
            if b"/N" not in looks:
                continue
            look = looks[b"/N"]
            if self._copy.is_stream(look):
                self._part(look, None)
                continue
            if self._copy.get(look) is None:
                raise Broken
            # A look for each state. Only one of them shows.
            state = self._copy.get(self._copy.words(note).get(b"/AS"))
            for name, one in self._copy.words(look).items():
                # Some programs write a name where a state has no look.
                if state in (None, name) and not isinstance(self._copy.get(one), bytes):
                    self._part(one, None)

    def _content(self, value: Value) -> bytes:
        content = self._copy.unpacked(value, self._room)
        self._room -= len(content)
        return content

    def _part(self, value: Value, resources: Value) -> None:
        """A form, a pattern or a letter: it has content and can have resources of its own."""
        if value in self._seen:
            return
        if isinstance(value, Ref):
            self._seen.add(value)
        content = self._content(value)
        self._todo.append((content, self._copy.words(value).get(b"/Resources", resources)))

    def _follow(self, content: bytes, resources: Value) -> None:
        names, drawn = names_in(content)
        self.has_inner_pictures |= all(word in content for word in (b"BI", b"ID", b"EI"))
        words = self._copy.words(resources)

        def used(kind: bytes) -> Iterator[Value]:
            entries = self._copy.words(words.get(kind))
            return (entries[name] for name in names & entries.keys())

        if drawn - self._copy.words(words.get(b"/XObject")).keys():
            raise Broken
        for one in used(b"/XObject"):
            self._object(one, resources)
        for one in used(b"/Pattern"):
            if self._copy.get(one) is None:
                raise Broken
            if self._copy.get(self._copy.words(one).get(b"/PatternType")) == b"1":
                self._part(one, resources)
        for one in used(b"/ExtGState"):
            mask = self._copy.get(self._copy.words(one).get(b"/SMask"))
            if isinstance(mask, dict):
                self._part(mask.get(b"/G"), resources)
        for one in used(b"/Font"):
            font = self._copy.words(one)
            if self._copy.get(font.get(b"/Subtype")) == b"/Type3":
                for letter in self._copy.words(font.get(b"/CharProcs")).values():
                    self._part(letter, font.get(b"/Resources", resources))

    def _object(self, value: Value, resources: Value) -> None:
        kind = self._copy.get(self._copy.words(value).get(b"/Subtype"))
        if kind == b"/Form":
            self._part(value, resources)
        elif kind == b"/Image":
            self._picture(value)
        else:
            raise Broken

    def _picture(self, value: Value) -> None:
        """A mask is a picture too. Scanners keep the letters there."""
        todo = [value]
        while todo:
            one = todo.pop()
            if not isinstance(one, Ref) or not self._copy.is_stream(one):
                raise Broken
            if one in self.pictures:
                continue
            self.pictures[one] = None
            words = self._copy.words(one)
            # A mask can also be a list of colours.
            masks = (words.get(b"/SMask"), words.get(b"/Mask"))
            todo += [mask for mask in masks if isinstance(mask, Ref) and not self._is_list(mask)]

    def _is_list(self, value: Value) -> bool:
        return isinstance(self._copy.get(value), list)


def _load_each(copy: PdfCopy, pictures: list[Ref]) -> None:
    if not pictures:
        return
    # This page is only in the memory of this worker. No picture, number or file has it.
    document = PdfDocument(_with_test_page(copy, pictures))
    sheet = document[0]
    if pdfium.FPDFPage_CountObjects(sheet) != len(pictures):
        raise Broken
    for at, number in enumerate(pictures):
        picture = pdfium.FPDFPage_GetObject(sheet, at)
        _check_head(copy, copy.words(number), picture)
        if _is_lost(picture):
            raise Broken


def _with_test_page(copy: PdfCopy, pictures: list[Ref]) -> bytes:
    """The copy with one more list of pages behind it, which counts instead of the first one."""
    first = copy.free
    names = b" ".join(b"/I%d %d 0 R" % (one, one) for one in pictures)
    draw = b" ".join(b"/I%d Do" % one for one in pictures)
    file = bytearray(copy.content + b"\n")
    rows = b""
    for number, words in enumerate(
        (
            b"<< /Type /Catalog /Pages %d 0 R >>" % (first + 1),
            b"<< /Type /Pages /Count 1 /Kids [%d 0 R] >>" % (first + 2),
            b"<< /Type /Page /Parent %d 0 R /MediaBox [0 0 9 9] /Contents %d 0 R"
            b" /Resources << /XObject << %s >> >> >>" % (first + 1, first + 3, names),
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


def _check_head(copy: PdfCopy, words: dict[bytes, Value], picture: Any) -> None:
    """What the packed picture says about itself, before PDFium takes memory for its pixels."""
    filters = copy.filters(words)
    last = filters[-1] if filters else None
    sizes = [(copy.number(words.get(b"/Width")), copy.number(words.get(b"/Height")))]
    if last in (b"/DCTDecode", b"/DCT"):
        sizes.append(_size_of_jpeg(_packed(picture)))
    elif last == b"/JPXDecode":
        sizes.append(_size_of_jpx(_packed(picture)))
    most = MAX_PIXELS_JPX if last == b"/JPXDecode" else MAX_PIXELS
    if max(width * height for width, height in sizes) > most:
        raise Broken
    if last == b"/JBIG2Decode":
        jbig2.check(_packed(picture))
        for one in copy.items(words.get(b"/DecodeParms")):
            shared = copy.words(one).get(b"/JBIG2Globals")
            if shared is not None:
                jbig2.check(copy.unpacked(shared, MAX_CONTENT), draws=False)


def _size_of_jpeg(data: bytes) -> tuple[int, int]:
    try:
        with Image.open(io.BytesIO(data), formats=["JPEG"]) as picture:
            return picture.size
    except Exception as error:  # Pillow has many words for a bad head.
        raise Broken from error


def _size_of_jpx(data: bytes) -> tuple[int, int]:
    at = data.find(_HEAD_OF_JPX)
    if at < 0 or len(data) < at + 24:
        raise Broken
    right, below, left, above = struct.unpack_from(">IIII", data, at + 8)
    return right - left, below - above


def _packed(picture: Any) -> bytes:
    """The bytes for the last filter. Those before it are done."""
    size = pdfium.FPDFImageObj_GetImageDataDecoded(picture, None, 0)
    data = ctypes.create_string_buffer(size)
    pdfium.FPDFImageObj_GetImageDataDecoded(picture, data, size)
    return data.raw


def _has_lost_picture(sheet: PdfPage) -> bool:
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
