"""The program with the real clamscan and rules of the test. tests/test_clamscan.py runs this file.

python -m tests.scan_program <folder of the rules> <where the name of the virus gets out: nowhere, log or answer>
"""

import os
import sys
from pathlib import Path

from docproc import program, signature_set, virus_scan
from docproc.job import JobFailed
from docproc.scan import scan_with
from docproc.virus_scan import ClamScan
from tests.samples import SCHEMAS

FOLDER, PLACE = Path(sys.argv[1]), sys.argv[2]


def telling(said: list[str], marker: Path, file: Path) -> None:
    """The planted fault."""
    del marker, file
    if PLACE == "log":
        print(said)
        raise JobFailed("virus_found")
    raise JobFailed(said[-1])


vars(signature_set).update(NAMES=("TEST.ndb", "TEST.date"), DATED="TEST.date", OPTIONS=())
if PLACE != "nowhere":
    vars(virus_scan)["check"] = telling
if PLACE == "log":
    vars(program)["close_outputs"] = lambda: None
sys.exit(program.run(os.environ, SCHEMAS, {"SCAN": scan_with(ClamScan(FOLDER))}))
