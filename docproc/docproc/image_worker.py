"""The pdf worker that makes the picture of a page (part 05, section 6.3). It gets a path and no key.

python -m docproc.image_worker <file> <page> <turned or -1> <most pixels> <longest side> <most bytes of memory>

It prints "ready", and then one line of JSON: {"fault": code}, or "type", "width", "height", "turned"
and "content" in base64. "turned" is how far the page is turned clockwise from what the file holds.
"""

import base64
import io
import json
import re
import resource
import sys
from collections.abc import Callable, Iterator
from typing import Any

from PIL import Image, ImageChops
from pypdfium2 import PdfDocument, PdfPage
from pypdfium2 import raw as pdfium

from docproc import file_type
from docproc.file_type import JPEG, MAX_IMAGE_BYTES, PDF, PNG
from docproc.worker_process import READY

SMALL_PNG = 500_000  # bytes. Above it a JPEG is smaller
# All that Pillow may open. It knows more than 40 forms, and each is one more parser for a hostile file.
_FORMATS = {JPEG: "JPEG", PNG: "PNG"}
_POINTS_TO_300_DPI = 300 / 72  # so a small receipt does not become very large
_FIELD = re.compile(rb"/Subtype\s*/Widget\b")
_QUALITIES = (85, 70)
_SMALLER = 0.8
_ORIENTATION = 0x0112  # of Exif: how the camera was held
# How far to turn clockwise. The even ones and 5 and 7 are mirrored first.
_TURNS = {3: 180, 4: 180, 5: 270, 6: 90, 7: 90, 8: 270}
_MIRRORED = frozenset([2, 4, 5, 7])
_TURN_BACK = {
    90: Image.Transpose.ROTATE_270,
    180: Image.Transpose.ROTATE_180,
    270: Image.Transpose.ROTATE_90,
}


class TooLarge(Exception):
    """The page has more pixels than L47."""


def main(path: str, page: int, turned: int, max_pixels: int, side: int, max_memory: int) -> None:
    resource.setrlimit(resource.RLIMIT_AS, (max_memory, max_memory))
    resource.setrlimit(resource.RLIMIT_FSIZE, (0, 0))
    # We compare the pixels with L47 ourselves. The library has another limit.
    Image.MAX_IMAGE_PIXELS = None
    _write(READY)
    try:
        answer = _answer(path, page, None if turned < 0 else turned, max_pixels, side)
    except TooLarge:
        answer = {"fault": "page_too_large"}
    except Exception:  # Each fault of a parser costs only this page.
        answer = {"fault": "file_damaged"}
    _write(json.dumps(answer))


def _write(line: str) -> None:
    sys.stdout.write(line + "\n")
    sys.stdout.flush()


def _answer(
    path: str, page: int, turned: int | None, max_pixels: int, side: int
) -> dict[str, object]:
    with open(path, "rb") as file:
        kind = file_type.type_of(file)
    if kind == PDF:
        picture, turned = _drawn(path, page, turned, max_pixels, side)
    elif kind in _FORMATS and page == 1:
        picture, turned = _opened(path, kind, turned, max_pixels, side)
    else:
        raise ValueError
    name, content, size = _packed(picture)
    return {
        "type": name,
        "width": size[0],
        "height": size[1],
        "turned": turned,
        "content": base64.b64encode(content).decode(),
    }


def _drawn(
    path: str, page: int, turned: int | None, max_pixels: int, side: int
) -> tuple[Image.Image, int]:
    document = PdfDocument(path)
    # Else the values of form fields are missing. PDFium has no engine for scripts.
    document.init_forms()
    sheet = document[page - 1]
    width, height = sheet.get_size()
    # PDFium rounds up, so this is a little less than the limit.
    scale = min((side - 0.01) / max(width, height), _POINTS_TO_300_DPI)
    if width * height * scale**2 > max_pixels:
        raise TooLarge
    if _has_lost_picture(sheet):
        raise ValueError
    own = sheet.get_rotation()
    turned = own if turned is None else turned
    picture = _render(sheet, scale, turned - own)
    if _has_lost_field(document, sheet):
        copy = PdfDocument(_with_fields_as_notes(document))
        picture = ImageChops.darker(picture, _render(copy[page - 1], scale, turned - own))
    return picture, turned


def _render(sheet: PdfPage, scale: float, turn: int) -> Image.Image:
    picture: Image.Image = sheet.render(scale=scale, rotation=turn % 360).to_pil()
    return picture.convert("RGB")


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


def _has_lost_field(document: PdfDocument, sheet: PdfPage) -> bool:
    """A field that the form of the file does not name. PDFium does not draw it.

    Files that somebody has split often have such fields, and their values must be in the picture.
    """
    for at in range(pdfium.FPDFPage_GetAnnotCount(sheet)):
        note = pdfium.FPDFPage_GetAnnot(sheet, at)
        if not note:
            continue
        try:
            if pdfium.FPDFAnnot_GetSubtype(note) == pdfium.FPDF_ANNOT_WIDGET and (
                document.formenv is None
                or pdfium.FPDFAnnot_GetFormFieldType(document.formenv, note) < 0
            ):
                return True
        finally:
            pdfium.FPDFPage_CloseAnnot(note)
    return False


def _with_fields_as_notes(document: PdfDocument) -> bytes:
    copy = io.BytesIO()
    document.save(copy, flags=pdfium.FPDF_REMOVE_SECURITY)
    return _FIELD.sub(lambda found: b"/Subtype/Stamp".ljust(len(found[0])), copy.getvalue())


def _opened(
    path: str, kind: str, turned: int | None, max_pixels: int, side: int
) -> tuple[Image.Image, int]:
    """The header is read here. The pixels are unpacked only when their number is good."""
    with Image.open(path, formats=[_FORMATS[kind]]) as picture:
        if picture.width * picture.height > max_pixels:
            raise TooLarge
        orientation = picture.getexif().get(_ORIENTATION, 1)
        # A JPEG can be unpacked with 1/2, 1/4 or 1/8 of its side, but not below this size.
        picture.draft(picture.mode, (side, side))
        plain = _on_white(_in_8_bits(picture, side))
    if orientation in _MIRRORED:
        plain = plain.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
    turned = _TURNS.get(orientation, 0) if turned is None else turned
    return plain.transpose(_TURN_BACK[turned]) if turned else plain, turned


def _in_8_bits(picture: Image.Image, side: int) -> Image.Image:
    """Grey, colour, or colour with see-through parts, and never larger than the limit."""
    if picture.mode.startswith("I;16"):
        picture = picture.point(lambda value: value * (1 / 256))
    if "transparency" in picture.info or picture.mode in ("LA", "PA", "RGBA"):
        mode = "RGBA"
    else:
        mode = "L" if picture.mode[0] in "1LI" else "RGB"
    # A copy of the largest picture needs 400 MB, so there is none without a reason.
    result = picture if picture.mode == mode else picture.convert(mode)
    result.thumbnail((side, side), Image.Resampling.LANCZOS)
    return result


def _on_white(picture: Image.Image) -> Image.Image:
    """A new picture, so nothing beside the pixels comes with it: no place, camera or profile."""
    clean = Image.new("L" if picture.mode == "L" else "RGB", picture.size, "white")
    clean.paste(picture, mask=picture if picture.mode == "RGBA" else None)
    return clean


def _packed(picture: Image.Image) -> tuple[str, bytes, tuple[int, int]]:
    content = _saved(picture, "PNG")
    if len(content) < SMALL_PNG:
        return PNG, content, picture.size
    while True:
        for quality in _QUALITIES:
            content = _saved(picture, "JPEG", quality=quality)
            if len(content) <= MAX_IMAGE_BYTES:
                return JPEG, content, picture.size
        width, height = (max(int(side * _SMALLER), 1) for side in picture.size)
        picture = picture.resize((width, height), Image.Resampling.LANCZOS)


def _saved(picture: Image.Image, kind: str, **more: int) -> bytes:
    file = io.BytesIO()
    picture.save(file, kind, **more)
    return file.getvalue()


if __name__ == "__main__":
    main(sys.argv[1], *map(int, sys.argv[2:]))
