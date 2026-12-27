"""The pdf worker of SCAN (part 04, section 20.2). It gets a path and no key, and "main" can kill it.

python -m docproc.scan_worker <file> <first page> <most pages> <most pixels> <most bytes of memory>

It prints "ready", and then one line of JSON for the file: {"fault": code} or {"mediaType": ..., "pages": [[w, h], ...]}.
Then comes one line for each page of a PDF from the first page on: {"page": n, "textLayer": true}.
"""

import io
import json
import re
import resource
import secrets
import sys
from pathlib import Path

from pypdfium2 import PdfDocument, PdfiumError
from pypdfium2 import raw as pdfium

from docproc import file_type
from docproc.pdf_page import read_page
from docproc.worker_process import READY

_COUNT = re.compile(rb"(/Count\s+)(\d+)")
_PASSWORD = (pdfium.FPDF_ERR_PASSWORD, pdfium.FPDF_ERR_SECURITY)


class Refused(Exception):
    """The file cannot be imported. The text is the failure code of part 04, section 8.4."""


def main(path: str, first: int, max_pages: int, max_pixels: int, max_memory: int) -> None:
    resource.setrlimit(resource.RLIMIT_AS, (max_memory, max_memory))
    resource.setrlimit(resource.RLIMIT_FSIZE, (0, 0))
    _write(READY)
    try:
        kind = _type(path)
        if kind != file_type.PDF:
            _say({"mediaType": kind, "pages": [_picture(path, kind, max_pixels)]})
            return
        document = _open(path)
        _say({"mediaType": kind, "pages": _sizes(document, max_pages)})
    except Refused as refused:
        _say({"fault": str(refused)})
        return
    for page in range(first, len(document) + 1):
        _say({"page": page, "textLayer": _has_text(document, page)})


def _say(value: dict[str, object]) -> None:
    _write(json.dumps(value))


def _write(line: str) -> None:
    sys.stdout.write(line + "\n")
    sys.stdout.flush()


def _type(path: str) -> str:
    with Path(path).open("rb") as file:
        kind = file_type.type_of(file)
    if kind is None:
        raise Refused("file_type_refused")
    return kind


def _picture(path: str, kind: str, max_pixels: int) -> tuple[int, int]:
    try:
        with Path(path).open("rb") as file:
            width, height = file_type.size_of_picture(file, kind)
    except file_type.Damaged as error:
        raise Refused("file_damaged") from error
    if width * height > max_pixels:
        raise Refused("page_too_large")
    return width, height


def _open(path: str) -> PdfDocument:
    """With a wrong password. PDFium asks for one only when the file is locked, and then it refuses.

    So a locked file does not pass, also when nobody needs a password for reading: clamscan can see such a
    file as open and scan only the locked bytes (part 04, section 20.4). "_pages_of_tree" finds the rest.
    """
    try:
        return PdfDocument(path, password=secrets.token_hex(16))
    except PdfiumError as error:
        needs_password = error.err_code in _PASSWORD
        raise Refused("file_has_password" if needs_password else "file_damaged") from error


def _sizes(document: PdfDocument, max_pages: int) -> list[tuple[float, float]]:
    count = len(document)
    if count < 1:
        raise Refused("file_damaged")
    if count > max_pages:
        raise Refused("too_many_pages")
    # With more pages a part of a paper is lost, and nobody knows. PDFium gives 0 for a million pages.
    if not 0 < _pages_of_tree(document) <= count:
        raise Refused("file_damaged")
    try:
        sizes = [document.get_page_size(at) for at in range(count)]
    except PdfiumError as error:
        raise Refused("file_damaged") from error
    if not all(0 < side < float("inf") for size in sizes for side in size):
        raise Refused("file_damaged")
    if any(side > file_type.MAX_SIDE_OF_PDF for size in sizes for side in size):
        raise Refused("page_too_large")
    return sizes


def _pages_of_tree(document: PdfDocument) -> int:
    """PDFium believes the number of pages in the file. Without a number it counts them itself.

    So it writes a copy, where no object is packed, and reads it again with 0 for each number.

    The copy keeps the lock. PDFium does not ask for a password when only the attachments are locked.
    """
    copy = io.BytesIO()
    try:
        document.save(copy, flags=pdfium.FPDF_NO_INCREMENTAL)
        content = copy.getvalue()
        if _is_locked(content):
            raise Refused("file_has_password")
        without = _COUNT.sub(lambda found: found[1] + b"0" * len(found[2]), content)
        counted = PdfDocument(without)
    except PdfiumError as error:
        raise Refused("file_damaged") from error
    try:
        return len(counted)
    finally:
        counted.close()


def _is_locked(copy: bytes) -> bool:
    """PDFium writes the name of the lock in one way, at the end of the copy, behind this place."""
    place = copy[copy.rindex(b"startxref") :].split()[1]
    return b"/Encrypt" in copy[int(place) :]


def _has_text(document: PdfDocument, page: int) -> bool:
    """The same decision as in OCR. A damaged page has no usable text layer."""
    try:
        return read_page(document, page - 1).text is not None
    except (PdfiumError, ValueError, MemoryError):
        return False


if __name__ == "__main__":
    main(sys.argv[1], *map(int, sys.argv[2:]))
