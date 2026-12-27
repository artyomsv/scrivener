"""The process of docproc: its walls, its folders and its start values (part 04, section 20.3)."""

import ctypes
import os
import resource
import time
from collections.abc import Mapping
from pathlib import Path

from docproc.channel import Channel
from docproc.contract import Contract
from docproc.job import Job, TimeOver, Worker
from docproc.leftovers import adopt_orphans
from docproc.scan import no_virus_scan, scan_with

# Only these two come from the runner (part 04, section 15.3).
URL = "DOCVAULT_GATEWAY_URL"
CERTIFICATE = "DOCVAULT_GATEWAY_CERT"

# In the image the schemas are beside the package.
SCHEMAS = Path(__file__).parents[1] / "contract" / "v1"

# 2026-12-01. A clock before this day would also take old virus signatures for new ones.
_OLDEST_TIME = 1_796_083_200

# From <sys/prctl.h>.
_GET_DUMPABLE, _SET_DUMPABLE = 3, 4

# SCAN ends as "internal_error" until artyomsv/scrivener#376 brings the virus scan: no file is clean
# without one. OCR has its work in docproc/ocr.py, but no pictures (artyomsv/scrivener#398) and no engine
# (artyomsv/scrivener#400). A type without a worker also ends like this.
WORKERS: Mapping[str, Worker] = {"SCAN": scan_with(no_virus_scan)}


def hide_memory() -> None:
    """No other process of the same user can read the memory of this one: a file can take over its parser.

    A new program that this one starts does not have the setting. A plain fork would have a copy of
    the keys, so a worker is always a new program.
    """
    kernel = ctypes.CDLL(None, use_errno=True)
    if kernel.prctl(_SET_DUMPABLE, 0, 0, 0, 0) or kernel.prctl(_GET_DUMPABLE, 0, 0, 0, 0):
        raise OSError(ctypes.get_errno(), "The memory of this program is open")


def close_outputs() -> None:
    """Sends all text to nowhere, also that of other programs and of libraries in C."""
    nowhere = os.open(os.devnull, os.O_RDWR)
    for number in (0, 1, 2):
        os.dup2(nowhere, number)
    os.close(nowhere)


def no_core_dump() -> None:
    """The limit is 1 and not 0: part 04, section 15.2 has the reason."""
    resource.setrlimit(resource.RLIMIT_CORE, (1, 1))


def make_folders(environment: Mapping[str, str]) -> Path:
    """Gives the folder for the inputs. Nothing of another job may be there."""
    home, temporary = Path(environment["HOME"]), Path(environment["TMPDIR"])
    work = home.parent
    if temporary.parent != work or any(work.iterdir()):
        raise ValueError("HOME and TMPDIR are not in one empty folder")
    os.umask(0o077)
    inputs = work / "in"
    for folder in (home, temporary, work / "clam", inputs):
        folder.mkdir()
    return inputs


def check_clock() -> None:
    if time.time() < _OLDEST_TIME:
        raise ValueError("The clock of this machine is wrong")


def run(
    environment: Mapping[str, str], schemas: Path = SCHEMAS, workers: Mapping[str, Worker] = WORKERS
) -> int:
    """Gives the exit code. 0: a result or a failure code arrived. 1: all else (part 04, 15.1)."""
    no_core_dump()
    close_outputs()
    try:
        hide_memory()
        adopt_orphans()
        inputs = make_folders(environment)
        check_clock()
        channel = Channel(environment[URL], environment[CERTIFICATE])
        Job(channel, Contract(schemas), inputs, workers).run()
    except (Exception, TimeOver):  # Nobody can read a text here.
        return 1
    return 0
