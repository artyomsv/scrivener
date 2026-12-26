"""The fake gateway as its own program, for one job. ci/test-images.sh starts it in the image.

It prints "listening", then one line for each call, and the end of the job as the last line.
"""

import sys
from pathlib import Path
from threading import Event

from tests.fake_gateway import Call, FakeGateway, Reply, Service
from tests.samples import locked_file, packet

FILE = b"CANARY-text"


class Printing(Service):
    def __init__(self) -> None:
        super().__init__(packet("SCAN", FILE), {1: locked_file(FILE)})
        self.done = Event()

    def __call__(self, call: Call) -> Reply | None:
        print(call.line, flush=True)
        reply = super().__call__(call)
        if self.end is not None:
            print(self.end.headers["X-Docvault-End"], flush=True)
            self.done.set()
        return reply


if __name__ == "__main__":
    folder = Path(sys.argv[1])
    service = Printing()
    address = ("0.0.0.0", 8443)
    with FakeGateway(folder / "unit.crt", folder / "unit.key", service, address):
        print("listening", flush=True)
        service.done.wait()
