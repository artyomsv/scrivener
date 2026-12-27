"""Runs the worker of SCAN with a wall in the kernel: a try to make a socket ends the process.

python -m tests.no_network control
python -m tests.no_network <the words of docproc.scan_worker>
"""

import ctypes
import platform
import socket
import struct
import sys

from docproc import scan_worker

_SOCKET = {"x86_64": 41, "aarch64": 198}
_NO_NEW_PRIVILEGES, _SECCOMP, _FILTER = 38, 22, 2
_LOAD, _IS_EQUAL, _RETURN = 0x20, 0x15, 0x06
_KILL, _ALLOW = 0x8000_0000, 0x7FFF_0000


class _Program(ctypes.Structure):
    _fields_ = (("length", ctypes.c_ushort), ("steps", ctypes.c_char_p))


def forbid_sockets() -> None:
    steps = b"".join(
        struct.pack("=HBBI", *step)
        for step in (
            (_LOAD, 0, 0, 0),  # the number of the call
            (_IS_EQUAL, 0, 1, _SOCKET[platform.machine()]),
            (_RETURN, 0, 0, _KILL),
            (_RETURN, 0, 0, _ALLOW),
        )
    )
    library = ctypes.CDLL(None, use_errno=True)
    program = _Program(4, steps)
    if library.prctl(_NO_NEW_PRIVILEGES, 1, 0, 0, 0) or library.prctl(
        _SECCOMP, _FILTER, ctypes.byref(program), 0, 0
    ):
        raise OSError(ctypes.get_errno(), "no wall")


if __name__ == "__main__":
    forbid_sockets()
    if sys.argv[1] == "control":
        socket.socket()
    else:
        scan_worker.main(sys.argv[1], *map(int, sys.argv[2:]))
