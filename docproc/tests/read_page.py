"""Reads one page in a process of its own, like the pdf worker, and prints one line of numbers.

python -m tests.read_page <file.pdf>
"""

import json
import sys
import time
from pathlib import Path

from pypdfium2 import PdfDocument

from docproc.pdf_page import read_page


def main(path: str) -> None:
    begin = time.monotonic()
    reading = read_page(PdfDocument(path), 0)
    seconds = time.monotonic() - begin
    # Linux keeps the peak of the parent in "ru_maxrss". This one begins with the program.
    status = Path("/proc/self/status").read_text("ascii")
    peak = next(int(row.split()[1]) for row in status.splitlines() if row.startswith("VmHWM"))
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
                "megabytes": peak // 1024,
            }
        )
    )


if __name__ == "__main__":
    main(sys.argv[1])
