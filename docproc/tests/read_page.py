"""Reads one page in a process of its own, like the pdf worker, and prints one line of numbers.

python -m tests.read_page <file.pdf>
"""

import json
import resource
import sys
import time

from pypdfium2 import PdfDocument

from docproc.pdf_page import read_page


def main(path: str) -> None:
    begin = time.monotonic()
    reading = read_page(PdfDocument(path), 0)
    seconds = time.monotonic() - begin
    peak = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss // 1024
    text = reading.text
    print(
        json.dumps(
            {
                "choice": reading.choice.name,
                "turned": reading.turned,
                "characters": len(text.text) if text else 0,
                "words": len(text.words) if text else 0,
                "blocks": [block["kind"] for block in text.blocks][:3] if text else [],
                "seconds": round(seconds, 2),
                "megabytes": peak,
            }
        )
    )


if __name__ == "__main__":
    main(sys.argv[1])
