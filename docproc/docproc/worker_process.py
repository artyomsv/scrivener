"""Runs a worker that parses a file, as its own process (part 04, section 20.2).

It starts as a new program, so nothing of the memory of "main" is in it: no key and no packet. It gets
only its words. The user is the same, but "main" is not readable (program.py). It answers with lines on
a pipe.
"""

import os
import select
import signal
import subprocess
import sys
import time
from collections.abc import Iterator
from contextlib import suppress
from pathlib import Path

from docproc.leftovers import end_leftovers

_FOLDER = Path(__file__).parents[1]
_CHUNK = 65_536
READY = "ready"  # the first line of each worker, before it looks at its file


class WorkerDied(Exception):
    """It took too long, said too much or ended with a fault. The main process goes on."""


class Worker:
    """One process. Each line has its own time, and "close" ends the process in each case."""

    def __init__(
        self,
        module: str,
        *words: object,
        max_bytes: int,
        max_line: int | None = None,
        end_code: int = 0,
    ) -> None:
        self._left = max_bytes
        self._max_line = max_line or max_bytes
        self._end_code = end_code
        self._waiting = bytearray()
        self._process = subprocess.Popen(
            [sys.executable, "-B", "-m", module, *map(str, words)],
            cwd="/",
            env={"PYTHONPATH": str(_FOLDER)},
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,
            start_new_session=True,
        )

    def wait_until_ready(self, seconds: float) -> None:
        """WorkerDied here is a fault of ours and not of the file."""
        if self.line(seconds) != READY.encode():
            raise WorkerDied

    def line(self, seconds: float) -> bytes | None:
        """None: the worker ended well."""
        end = time.monotonic() + seconds
        seen = 0
        while (size := self._waiting.find(b"\n", seen)) < 0:
            seen = len(self._waiting)
            data = self._read(end)
            if not data:
                self._check_end(end)
                return None
            self._left -= len(data)
            if self._left < 0 or seen + len(data) > self._max_line + _CHUNK:
                raise WorkerDied
            self._waiting += data
        line = bytes(self._waiting[:size])
        del self._waiting[: size + 1]
        return line

    def _read(self, end: float) -> bytes:
        assert self._process.stdout is not None
        pipe = self._process.stdout.fileno()
        if not select.select([pipe], [], [], max(end - time.monotonic(), 0))[0]:
            raise WorkerDied
        return os.read(pipe, _CHUNK)

    def _check_end(self, end: float) -> None:
        try:
            code = self._process.wait(max(end - time.monotonic(), 0))
        except subprocess.TimeoutExpired as error:
            raise WorkerDied from error
        if code != self._end_code or self._waiting:
            raise WorkerDied

    def close(self) -> None:
        """Also ends all that the worker started. JobFailed when something of it stays."""
        with suppress(ProcessLookupError):
            os.killpg(self._process.pid, signal.SIGKILL)
        assert self._process.stdout is not None
        try:
            end_leftovers()
            self._process.wait()  # It has ended, so this only tells it to "subprocess".
        finally:
            self._process.stdout.close()


def lines(worker: Worker, first_seconds: float, seconds: float, end: float) -> Iterator[bytes]:
    """All lines. "end" is a time of the clock "monotonic" for the whole worker."""
    wait = first_seconds
    while (line := worker.line(min(wait, end - time.monotonic()))) is not None:
        yield line
        wait = seconds
