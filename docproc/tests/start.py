"""Starts the real program with a worker that prints. tests/test_program.py runs this file."""

import os
import subprocess
import sys
from collections.abc import Mapping
from pathlib import Path

from docproc import program
from docproc.job import JobFailed, Result, Send
from docproc.packet import Packet
from tests.samples import SCHEMAS


def printing(given: Packet, files: Mapping[int, Path], send: Send) -> Result:
    del given, send
    text = files[1].read_text(encoding="utf-8")
    print(text)
    print(text, file=sys.stderr, flush=True)
    # A program that the worker starts has the same outputs. The image has no shell, so it is Python.
    subprocess.run([sys.executable, "-c", "import sys; print(sys.argv[1])", text], check=True)
    os.write(1, text.encode())
    raise JobFailed("ocr_failed")


sys.exit(program.run(os.environ, SCHEMAS, {"OCR": printing}))
