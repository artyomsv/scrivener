"""A worker that leaves processes behind. tests/start.py runs it.

python -m tests.leaving_worker leave   leaves a process with a child, each in its own session
python -m tests.leaving_worker hold    leaves a process that holds this worker with "ptrace"

It prints the numbers of the processes.
"""

import ctypes
import os
import subprocess
import sys
import time

_SEIZE = 0x4206  # of <sys/ptrace.h>
# Of the kernel module Yama, which else refuses a child that wants to hold its parent.
_SET_TRACER, _ANYBODY = 0x59616D61, ctypes.c_ulong(-1)


def main(kind: str) -> None:
    kernel = ctypes.CDLL(None)
    match kind:
        case "leave":
            _say(_start("parent"))
        case "parent":
            _say(_start("child"))
            time.sleep(30)
        case "child":
            _say("")
            time.sleep(30)
        case "hold":
            kernel.prctl(_SET_TRACER, _ANYBODY, 0, 0, 0)
            _say(_start("holder"))
            time.sleep(30)
        case "holder":
            if kernel.ptrace(_SEIZE, os.getppid(), None, None) != 0:
                sys.exit(1)
            _say("")
            time.sleep(30)


def _say(numbers: str) -> None:
    sys.stdout.write(numbers + "\n")
    sys.stdout.flush()


def _start(kind: str) -> str:
    """The number of the new process, and what it says when it is ready."""
    words = [sys.executable, "-B", "-m", "tests.leaving_worker", kind]
    process = subprocess.Popen(words, stdout=subprocess.PIPE, start_new_session=True)
    assert process.stdout is not None
    line = process.stdout.readline().decode()
    if not line:
        sys.exit(1)
    return f"{process.pid} {line.strip()}"


if __name__ == "__main__":
    main(sys.argv[1])
