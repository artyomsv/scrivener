"""Reads one page of a PDF with PDFium (part 05, section 6.1).

PDFium is C++ code and gets the bytes of a stranger. A signal of Python does not stop it. So only the
pdf worker calls this file: "main" can kill that process after the time of L46.
"""

import math
from dataclasses import dataclass, field, replace
from typing import Any

import pypdfium2.raw as pdfium
from pypdfium2 import PdfDocument, PdfiumError, PdfMatrix, PdfPage

from docproc.layout import blocks_of
from docproc.page_text import MAX_CHARACTERS, PageText, TooMuchText, build
from docproc.places import Box, Sheet
from docproc.text_layer import Character, Choice, Layer, choose
from docproc.turn import turn_of

# Lines, areas and pictures, and form fields and notes. Above it nobody looks at each one.
MAX_PARTS = 200_000
MAX_NOTES = 10_000

# PDFium gives this for a hyphen at the end of a line, and then no line end.
_HYPHEN_AND_LINE_END = 2
_NO_FORM = (
    pdfium.FPDF_TEXTRENDERMODE_INVISIBLE,
    pdfium.FPDF_TEXTRENDERMODE_CLIP,
)
# These show nothing of their own on the page.
_NOT_DRAWN = (pdfium.FPDF_ANNOT_LINK, pdfium.FPDF_ANNOT_POPUP)
# The text of these is not in the text layer.
_WITH_TEXT = (pdfium.FPDF_ANNOT_WIDGET, pdfium.FPDF_ANNOT_FREETEXT, pdfium.FPDF_ANNOT_STAMP)
_HIDDEN = pdfium.FPDF_ANNOT_FLAG_HIDDEN | pdfium.FPDF_ANNOT_FLAG_NOVIEW


@dataclass(frozen=True)
class Reading:
    """What the file says about a page. Without a text, OCR must read the picture of the page."""

    choice: Choice
    turned: int
    text: PageText | None = field(default=None, repr=False)


def read_page(document: PdfDocument, at: int) -> Reading:
    """The first page is 0. PdfiumError or ValueError: the page is damaged."""
    page = document[at]
    try:
        sheet = Sheet(*page.get_bbox(), turned=page.get_rotation())
        try:
            return _read(page, sheet)
        except TooMuchText:
            return Reading(Choice.OCR, sheet.turned)
    finally:
        page.close()


def _read(page: PdfPage, sheet: Sheet) -> Reading:
    characters = _characters(page)
    marks, pictures = _parts(page, sheet)
    notes, fields = _notes(page)
    upright = replace(sheet, turned=turn_of(characters, sheet))
    layer = Layer(upright, characters, pictures, marks + notes, fields)
    choice = choose(layer)
    text = None if choice is Choice.OCR else build(blocks_of(layer))
    return Reading(choice, upright.turned, text)


def _characters(page: PdfPage) -> list[Character]:
    text = page.get_textpage()
    try:
        count = pdfium.FPDFText_CountChars(text)
        if count < 0:
            raise PdfiumError("No text layer")
        if count > MAX_CHARACTERS:
            raise TooMuchText
        characters = []
        for at in range(count):
            one = _character(text, at)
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
        return Character(code, (0, 0, 0, 0), 0)
    place, matrix = pdfium.FS_RECTF(), pdfium.FS_MATRIX()
    found = pdfium.FPDFText_GetLooseCharBox(text, at, place) and pdfium.FPDFText_GetMatrix(
        text, at, matrix
    )
    thing = pdfium.FPDFText_GetTextObject(text, at)
    return Character(
        code,
        (place.left, place.bottom, place.right, place.top) if found else (math.nan,) * 4,
        pdfium.FPDFText_GetFontSize(text, at) * math.hypot(matrix.c, matrix.d),
        drawn=not thing or pdfium.FPDFTextObj_GetTextRenderMode(thing) not in _NO_FORM,
        known=pdfium.FPDFText_HasUnicodeMapError(text, at) != 1,
        # A PDF counts against the clock. The line goes to the left when it needs a turn of 180.
        angle=math.degrees(math.atan2(matrix.b, matrix.a)),
    )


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


def _notes(page: PdfPage) -> tuple[int, int]:
    """How many form fields and notes the page shows, and how many of them can hold a text."""
    count = pdfium.FPDFPage_GetAnnotCount(page)
    if count > MAX_NOTES:
        return count, count
    kinds = [kind for at in range(count) if (kind := _kind_of_note(page, at)) is not None]
    return len(kinds), sum(kind in _WITH_TEXT for kind in kinds)


def _kind_of_note(page: PdfPage, at: int) -> int | None:
    """None when it shows nothing, like the field of a signature without a picture."""
    note = pdfium.FPDFPage_GetAnnot(page, at)
    if not note:
        return None
    try:
        kind: int = pdfium.FPDFAnnot_GetSubtype(note)
        place = pdfium.FS_RECTF()
        seen = (
            kind not in _NOT_DRAWN
            and not pdfium.FPDFAnnot_GetFlags(note) & _HIDDEN
            and pdfium.FPDFAnnot_GetRect(note, place)
            and place.left != place.right
            and place.bottom != place.top
        )
        return kind if seen else None
    finally:
        pdfium.FPDFPage_CloseAnnot(note)
