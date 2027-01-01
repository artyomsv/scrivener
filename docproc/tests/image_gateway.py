"""The fake gateway as its own program, for one job. ci/test-images.sh starts it in the image.

It prints "listening", then one line for each call, and the end of the job as the last line. A call with
the text of the file in it gets a line more.

python -m tests.image_gateway <folder of the certificate> [page: an OCR job for a page with a text]
"""

import sys
from pathlib import Path
from threading import Event

from tests.fake_gateway import Call, FakeGateway, Reply, Service
from tests.pdfs import pdf, text
from tests.samples import locked_file, packet

FILE = b"CANARY-text"
PAGE = pdf(text(50, 700, "CANARY-text with more than fifty characters, so that it counts"))
WORK = {"firstPage": 1, "lastPage": 1, "ocrPages": [], "languages": ["deu"]}


class Printing(Service):
    def __init__(self, page: bool = False) -> None:
        given = packet("OCR", PAGE, work=WORK) if page else packet("SCAN", FILE)
        super().__init__(given, {1: locked_file(PAGE if page else FILE)})
        self.done = Event()

    def __call__(self, call: Call) -> Reply | None:
        print(call.line, flush=True)
        if FILE in call.body or FILE.decode() in repr(call):
            print("The text of the file is not locked", flush=True)
        reply = super().__call__(call)
        if self.end is not None:
            print(self.end.headers["X-Docvault-End"], flush=True)
            self.done.set()
        return reply


if __name__ == "__main__":
    folder = Path(sys.argv[1])
    service = Printing(page=sys.argv[2:] == ["page"])
    address = ("0.0.0.0", 8443)
    with FakeGateway(folder / "unit.crt", folder / "unit.key", service, address):
        print("listening", flush=True)
        service.done.wait()
