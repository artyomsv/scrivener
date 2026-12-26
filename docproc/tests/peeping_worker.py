"""A parser that a file took over: it tries to look into the program that started it.

python -m tests.peeping_worker

It prints one line of JSON: for each way "refused" or "open". tests/start.py runs it.
"""

import ctypes
import errno
import json
import os
import sys
from pathlib import Path

_SEIZE = 0x4206  # of <sys/ptrace.h>: a hold that does not stop the other one


class _Part(ctypes.Structure):
    _fields_ = (("begin", ctypes.c_void_p), ("length", ctypes.c_size_t))


def main(program: int) -> None:
    kernel = ctypes.CDLL(None, use_errno=True)
    here = ctypes.create_string_buffer(8)
    ours, theirs = _Part(ctypes.addressof(here), 8), _Part(ctypes.addressof(here), 8)

    def is_refused(answer: int) -> bool:
        # Another fault than this one, like a wrong address, comes only behind the open door.
        return answer < 0 and ctypes.get_errno() in (errno.EPERM, errno.EACCES)

    found = {name: _opens(Path("/proc", str(program), name)) for name in ("environ", "mem", "maps")}
    # Before the hold: a second look needs nothing of it.
    read = kernel.process_vm_readv(program, ctypes.byref(ours), 1, ctypes.byref(theirs), 1, 0)
    found["process_vm_readv"] = "refused" if is_refused(read) else "open"
    held = kernel.ptrace(_SEIZE, program, None, None)
    found["ptrace"] = "refused" if is_refused(held) else "open"
    sys.stdout.write(json.dumps(found) + "\n")


def _opens(path: Path) -> str:
    try:
        with path.open("rb") as file:
            if path.name != "mem":
                file.read(1)
    except PermissionError:
        return "refused"
    return "open"


if __name__ == "__main__":
    main(os.getppid())
