"""Ends each process that a worker leaves behind (part 04, section 20.2).

A process can leave the group of its worker. Then the end of the group does not end it, and it could
change the memory of the next worker.
"""

import ctypes
import os
import signal
import time
from pathlib import Path

from docproc.job import JobFailed

SECONDS = 5

_SET_CHILD_SUBREAPER = 36  # from <sys/prctl.h>
_ALL_CHILDREN = 0x4000_0000  # __WALL of <sys/wait.h>: also those that give no signal at their end


def adopt_orphans() -> None:
    """A process whose parent ends becomes a child of this program, also outside of a container."""
    kernel = ctypes.CDLL(None, use_errno=True)
    if kernel.prctl(_SET_CHILD_SUBREAPER, 1, 0, 0, 0):
        raise OSError(ctypes.get_errno(), "This program cannot adopt processes")


def end_leftovers() -> None:
    """Call it after the end of each worker. Ends every child of this program and waits for it.

    The children of a child come back to this program when it ends, so one look is not enough.
    """
    end = time.monotonic() + SECONDS
    while _has_child():
        if time.monotonic() > end:
            raise JobFailed("internal_error")
        for child in _children():
            os.kill(child, signal.SIGKILL)
        time.sleep(0.01)


def _has_child() -> bool:
    """The kernel answers this, so nobody can hide. It also clears the ended ones away."""
    try:
        while os.waitpid(-1, os.WNOHANG | _ALL_CHILDREN)[0]:
            pass
    except ChildProcessError:
        return False
    return True


def _children() -> list[int]:
    """Nobody has waited for them yet, so the kernel cannot give their number to another process."""
    own, found = os.getpid(), []
    for file in Path("/proc").glob("[0-9]*/stat"):
        try:
            text = file.read_bytes()
        except OSError:  # It has just ended.
            continue
        # The name stands in brackets and can hold each sign. Then come the state and the parent.
        if int(text.rpartition(b")")[2].split()[1]) == own:
            found.append(int(file.parent.name))
    return found
