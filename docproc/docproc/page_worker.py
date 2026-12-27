"""The pdf worker of OCR (part 04, section 20.2). It gets a path and no key, and "main" can kill it.

python -m docproc.page_worker <file> <most bytes of memory> <page>...

It prints "ready", and then one line of JSON for each page, in the order of its words: {"page": n, "text": null} when the
page needs OCR, or also with "turned", "words" and "blocks" in the form of the page set.
"""

import json
import resource
import sys

from pypdfium2 import PdfDocument, PdfiumError

from docproc.pdf_page import read_page
from docproc.worker_process import READY


def main(path: str, max_memory: int, *pages: int) -> None:
    resource.setrlimit(resource.RLIMIT_AS, (max_memory, max_memory))
    resource.setrlimit(resource.RLIMIT_FSIZE, (0, 0))
    _write(READY)
    document = PdfDocument(path)
    for page in pages:
        # Only ASCII: the locale of a worker is not set.
        _write(json.dumps({"page": page, **_read(document, page)}))


def _write(line: str) -> None:
    sys.stdout.write(line + "\n")
    sys.stdout.flush()


def _read(document: PdfDocument, page: int) -> dict[str, object]:
    """A damaged page has no usable text layer, so OCR reads its picture."""
    try:
        reading = read_page(document, page - 1)
    except (PdfiumError, ValueError, IndexError, MemoryError):
        return {"text": None}
    if reading.text is None:
        return {"text": None}
    found = reading.text
    return {
        "turned": reading.turned,
        "text": found.text,
        "words": found.words,
        "blocks": found.blocks,
    }


if __name__ == "__main__":
    main(sys.argv[1], *map(int, sys.argv[2:]))
