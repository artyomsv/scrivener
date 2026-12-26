"""Reads one page of a PDF with PDFium (part 05, section 6.1).

PDFium is C++ code and gets the bytes of a stranger. A signal of Python does not stop it. So only the
pdf worker calls this file: "main" can kill that process after the time of L46.
"""

import math
from ctypes import c_double, c_void_p, cast
from dataclasses import dataclass, field, replace
from typing import Any

import pypdfium2.raw as pdfium
from pypdfium2 import PdfDocument, PdfiumError, PdfMatrix, PdfPage

from docproc.layout import blocks_of
from docproc.page_text import MAX_CHARACTERS, Doubt, PageText, TooMuchText, build
from docproc.places import ABOVE, BELOW, Box, Sheet, quarter
from docproc.text_layer import Character, Choice, Layer, choose
from docproc.turn import turn_of

# Pieces of text, lines, areas, pictures and forms, and then notes. Above it nobody looks at each one.
MAX_PARTS = 200_000
MAX_NOTES = 10_000

# PDFium gives this for a hyphen at the end of a line, and then no line end.
_HYPHEN_AND_LINE_END = 2
_NO_FORM = (
    pdfium.FPDF_TEXTRENDERMODE_INVISIBLE,
    pdfium.FPDF_TEXTRENDERMODE_CLIP,
)
# These show nothing on the page, or a link has a picture of its own.
_NOT_DRAWN = (pdfium.FPDF_ANNOT_LINK, pdfium.FPDF_ANNOT_POPUP)
_HIDDEN = pdfium.FPDF_ANNOT_FLAG_HIDDEN | pdfium.FPDF_ANNOT_FLAG_NOVIEW


@dataclass(frozen=True)
class Reading:
    """What the file says about a page. Without a text, OCR must read the picture of the page."""

    choice: Choice
    turned: int
    text: PageText | None = field(default=None, repr=False)
    doubt: str = ""  # why the text of a good layer is not taken


def read_page(document: PdfDocument, at: int) -> Reading:
    """The first page is 0. PdfiumError or ValueError: the page is damaged."""
    page = document[at]
    try:
        sheet = _sheet(page)
        try:
            return _read(page, sheet)
        except TooMuchText:
            return Reading(Choice.OCR, sheet.turned)
    finally:
        page.close()


def _sheet(page: PdfPage) -> Sheet:
    left, bottom, right, top = page.get_bbox()
    return Sheet(left, bottom, right, top, page.get_rotation())


def _read(page: PdfPage, sheet: Sheet) -> Reading:
    characters = _characters(page)
    marks, pictures = _parts(page, sheet)
    upright = replace(sheet, turned=turn_of(characters, sheet))
    layer = Layer(upright, characters, pictures, marks, _notes(page))
    choice = choose(layer)
    if choice is Choice.OCR:
        return Reading(choice, upright.turned)
    try:
        return Reading(choice, upright.turned, build(blocks_of(layer)))
    except Doubt as doubt:
        return Reading(Choice.OCR, upright.turned, doubt=str(doubt))


def _characters(page: PdfPage) -> list[Character]:
    text = page.get_textpage()
    try:
        count = pdfium.FPDFText_CountChars(text)
        if count < 0:
            raise PdfiumError("No text layer")
        if count > MAX_CHARACTERS:
            raise TooMuchText
        characters = []
        last = None
        for at in range(count):
            one = _character(text, at)
            if not one.added:
                thing = cast(pdfium.FPDFText_GetTextObject(text, at), c_void_p).value
                one, last = replace(one, begins=thing != last), thing
            characters.append(one)
            if one.code == _HYPHEN_AND_LINE_END:
                characters[-1:] = replace(one, code=ord("-")), replace(one, code=ord("\n"))
        return characters
    finally:
        text.close()


def _character(text: Any, at: int) -> Character:
    code = pdfium.FPDFText_GetUnicode(text, at)
    if pdfium.FPDFText_IsGenerated(text, at) == 1:
        # White space that PDFium added. It is not on the page, so its place says nothing.
        return Character(code, (0, 0, 0, 0), 0, added=True)
    place, matrix = pdfium.FS_RECTF(), pdfium.FS_MATRIX()
    x, y = c_double(), c_double()
    found = (
        pdfium.FPDFText_GetLooseCharBox(text, at, place)
        and pdfium.FPDFText_GetMatrix(text, at, matrix)
        and pdfium.FPDFText_GetCharOrigin(text, at, x, y)
    )
    thing = pdfium.FPDFText_GetTextObject(text, at)
    # A size below 0 turns the text by 180 degrees.
    size = pdfium.FPDFText_GetFontSize(text, at)
    up = matrix.c * size, matrix.d * size
    # A PDF counts against the clock. A line that goes up needs a turn of 90 with the clock.
    angle = math.degrees(math.atan2(matrix.b * size, matrix.a * size))
    box = (place.left, place.bottom, place.right, place.top)
    return Character(
        code,
        _even(box, (x.value, y.value), up, quarter(angle)) if found else (math.nan,) * 4,
        math.hypot(*up),
        drawn=not thing or pdfium.FPDFTextObj_GetTextRenderMode(thing) not in _NO_FORM,
        known=pdfium.FPDFText_HasUnicodeMapError(text, at) != 1,
        angle=angle,
    )


def _even(box: Box, origin: tuple[float, float], up: tuple[float, float], turn: int | None) -> Box:
    """The box with the same height for each letter of a size. The width stays."""
    if turn is None:
        return box
    side = 1 if turn % 180 == 0 else 0
    first, last = sorted((origin[side] - up[side] * BELOW, origin[side] + up[side] * ABOVE))
    return (box[0], first, box[2], last) if side else (first, box[1], last, box[3])


def _parts(page: PdfPage, sheet: Sheet) -> tuple[int, list[Box]]:
    """How much is drawn that is no text, and the places of the pictures.

    A picture can be in a form, and this form in another one. Each has its own matrix.
    """
    marks, seen = 0, 0
    pictures: list[Box] = []
    waiting: list[tuple[Any, PdfMatrix]] = [(None, PdfMatrix())]
    while waiting:
        form, outer = waiting.pop()
        count = (
            pdfium.FPDFFormObj_CountObjects(form) if form else pdfium.FPDFPage_CountObjects(page)
        )
        seen += max(count, 0)
        if seen > MAX_PARTS:
            # Take the careful way: as if one picture covers the page.
            return seen, [(sheet.left, sheet.bottom, sheet.right, sheet.top)]
        for at in range(count):
            thing = (
                pdfium.FPDFFormObj_GetObject(form, at)
                if form
                else pdfium.FPDFPage_GetObject(page, at)
            )
            kind = pdfium.FPDFPageObj_GetType(thing)
            if kind == pdfium.FPDF_PAGEOBJ_FORM:
                waiting.append((thing, _matrix(thing).multiply(outer)))
            elif kind == pdfium.FPDF_PAGEOBJ_IMAGE:
                marks += 1
                pictures.append(_matrix(thing).multiply(outer).on_rect(0, 0, 1, 1))
            elif kind != pdfium.FPDF_PAGEOBJ_TEXT:
                marks += 1
    return marks, pictures


def _matrix(thing: Any) -> PdfMatrix:
    matrix = pdfium.FS_MATRIX()
    if not pdfium.FPDFPageObj_GetMatrix(thing, matrix):
        raise PdfiumError("A part of the page has no place")
    return PdfMatrix.from_raw(matrix)


def _notes(page: PdfPage) -> int:
    """How many form fields and notes the page shows."""
    count: int = pdfium.FPDFPage_GetAnnotCount(page)
    return count if count > MAX_NOTES else sum(_is_shown(page, at) for at in range(count))


def _is_shown(page: PdfPage, at: int) -> bool:
    """Not hidden and with a size. The field of a signature can be without a picture."""
    note = pdfium.FPDFPage_GetAnnot(page, at)
    if not note:
        return False
    try:
        place = pdfium.FS_RECTF()
        return bool(
            (pdfium.FPDFAnnot_GetSubtype(note) not in _NOT_DRAWN or _has_picture(note))
            and not pdfium.FPDFAnnot_GetFlags(note) & _HIDDEN
            and pdfium.FPDFAnnot_GetRect(note, place)
            and place.left != place.right
            and place.bottom != place.top
        )
    finally:
        pdfium.FPDFPage_CloseAnnot(note)


def _has_picture(note: Any) -> bool:
    """The size counts the two bytes at the end of an empty text."""
    kind = pdfium.FPDF_ANNOT_APPEARANCEMODE_NORMAL
    return bool(pdfium.FPDFAnnot_GetAP(note, kind, None, 0) > 2)
