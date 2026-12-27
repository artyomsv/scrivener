"""Starts the real program with a worker of the test. tests/test_program.py runs this file.

python -m tests.start <kind of the work> [<file for what it found>]
"""

import ctypes
import json
import os
import subprocess
import sys
from collections.abc import Mapping
from pathlib import Path

from docproc import leftovers, program
from docproc.channel import Channel
from docproc.job import JobFailed, Result, Send
from docproc.packet import Packet
from docproc.worker_process import Worker
from tests.samples import SCHEMAS

# Of the kernel module Yama, which else refuses a child that wants to hold its parent.
_SET_TRACER, _ANYBODY = 0x59616D61, ctypes.c_ulong(-1)


def printing(given: Packet, files: Mapping[int, Path], send: Send) -> Result:
    del given, send
    text = files[1].read_text(encoding="utf-8")
    print(text)
    print(text, file=sys.stderr, flush=True)
    # A program that the worker starts has the same outputs. The image has no shell, so it is Python.
    subprocess.run([sys.executable, "-c", "import sys; print(sys.argv[1])", text], check=True)
    os.write(1, text.encode())
    raise JobFailed("ocr_failed")


def peeping(given: Packet, files: Mapping[int, Path], send: Send) -> Result:
    del given, files, send
    ctypes.CDLL(None).prctl(_SET_TRACER, _ANYBODY, 0, 0, 0)
    words = [sys.executable, "-B", "-m", "tests.peeping_worker"]
    done = subprocess.run(words, stdout=subprocess.PIPE, timeout=20, check=True)
    Path(sys.argv[2]).write_bytes(done.stdout)
    raise JobFailed("ocr_failed")


def leaving(given: Packet, files: Mapping[int, Path], send: Send) -> Result:
    del given, files, send
    worker = Worker("tests.leaving_worker", KIND.partition("-")[0], max_bytes=1000)
    left = [Path("/proc", number.decode()) for number in (worker.line(20) or b"").split()]
    before = [one.exists() for one in left]
    worker.close()
    Path(sys.argv[2]).write_text(json.dumps([before, [one.exists() for one in left]]))
    raise JobFailed("ocr_failed")


class WatchedChannel(Channel):
    """Writes down the walls before the program makes its key. Nobody else can see them."""

    def __init__(self, url: str, certificate: str) -> None:
        super().__init__(url, certificate)
        if len(sys.argv) > 2:
            outputs = [os.readlink(f"/proc/self/fd/{number}") for number in (0, 1, 2)]
            readable = ctypes.CDLL(None).prctl(program._GET_DUMPABLE, 0, 0, 0, 0)
            Path(sys.argv[2]).write_text(json.dumps({"outputs": outputs, "readable": readable}))


WORK = {
    "peep": peeping,
    "peep-open": peeping,
    "leave": leaving,
    "leave-stay": leaving,
    "hold": leaving,
}
KIND = sys.argv[1]
vars(program)["Channel"] = WatchedChannel
if KIND == "peep-open":
    vars(program)["hide_memory"] = lambda: None
elif KIND == "cannot-hide":
    vars(program)["_SET_DUMPABLE"] = -1  # The kernel does not know this number.
elif KIND == "leave-stay":
    # Nobody ends the process, as if it does not go away.
    vars(leftovers).update(_children=list, SECONDS=1)
sys.exit(program.run(os.environ, SCHEMAS, {"OCR": WORK.get(KIND, printing)}))
