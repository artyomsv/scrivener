"""Starts the real program with a worker of the test. tests/test_program.py runs this file.

python -m tests.start print | peep | peep-open [<file for what it found>]
"""

import ctypes
import json
import os
import subprocess
import sys
from collections.abc import Mapping
from pathlib import Path
from typing import Any

from docproc import program
from docproc.channel import Channel
from docproc.job import JobFailed, Result, Send
from docproc.packet import Packet
from tests.samples import SCHEMAS

# Of the kernel module Yama, which else refuses a child that wants to hold its parent.
_SET_TRACER, _ANYBODY = 0x59616D61, ctypes.c_ulong(-1)


def printing(given: Packet, files: Mapping[int, Path], send: Send) -> Result:
    del given, send
    text = files[1].read_text(encoding="utf-8")
    print(text)
    print(text, file=sys.stderr, flush=True)
    os.system(f"echo {text}")
    os.write(1, text.encode())
    raise JobFailed("ocr_failed")


def peeping(given: Packet, files: Mapping[int, Path], send: Send) -> Result:
    del given, files, send
    ctypes.CDLL(None).prctl(_SET_TRACER, _ANYBODY, 0, 0, 0)
    words = [sys.executable, "-B", "-m", "tests.peeping_worker"]
    done = subprocess.run(words, stdout=subprocess.PIPE, timeout=20, check=True)
    Path(sys.argv[2]).write_bytes(done.stdout)
    raise JobFailed("ocr_failed")


def outputs_first(channel: Channel, public: bytes) -> Any:
    """Writes down the outputs at the time of the key. Nobody else can see them."""
    if len(sys.argv) > 2:
        found = [os.readlink(f"/proc/self/fd/{number}") for number in (0, 1, 2)]
        Path(sys.argv[2]).write_text(json.dumps(found), encoding="ascii")
    return _ask_packet(channel, public)


_ask_packet = Channel.ask_packet
Channel.ask_packet = outputs_first  # type: ignore[method-assign]
if sys.argv[1] == "peep-open":
    vars(program)["hide_memory"] = lambda: None
WORK = printing if sys.argv[1] == "print" else peeping
sys.exit(program.run(os.environ, SCHEMAS, {"OCR": WORK}))
