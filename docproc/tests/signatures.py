"""Made-up files for the tests of the virus scan. Only the makers can sign a real set."""

import io
import tarfile
import time
from pathlib import Path

from docproc.virus_scan import _MARKER

WORD = "TEST-VIRUS-MARKER"
DAY = 86_400


def header(made: int | str) -> bytes:
    """The first 512 bytes of an official file."""
    return f"ClamAV-VDB:TEST:1:1:90:TEST:TEST:TEST:{made}".encode().ljust(512)


def cvd(first: str, made: int | str) -> bytes:
    """A header and a packed archive with a licence and one file. Nobody signed it."""
    packed = io.BytesIO()
    with tarfile.open(fileobj=packed, mode="w:gz") as archive:
        for name in ("COPYING", first):
            archive.addfile(tarfile.TarInfo(name))
    return header(made) + packed.getvalue()


def official_names(folder: Path, days: float = 1) -> Path:
    """Three files with the names, the form and the date of an official set."""
    folder.mkdir()
    made = int(time.time() - days * DAY)
    for name in ("main", "daily", "bytecode"):
        (folder / f"{name}.cvd").write_bytes(cvd(f"{name}.info", made))
    return folder


def rule(name: str, word: str, kind: int = 0, place: str = "*") -> str:
    """One rule of clamscan. Kind 0 is each file, 3 is the text of a page for a browser."""
    return f"{name}:{kind}:{place}:{word.encode().hex()}\n"


MARKER_RULE = rule("TEST.Marker", "".join(_MARKER))
VIRUS_RULE = rule("TEST.Virus", WORD)
# clamscan compares the text of such a page in small letters.
PAGE_RULE = rule("TEST.Page", WORD.lower(), 3)
# A page without its marks. clamscan writes a space for them.
SPLIT_RULE = rule("TEST.Split", "test-vir us-marker", 3)
# The same as PAGE_RULE for a plain text, which clamscan also changes before it looks at it.
TEXT_RULE = rule("TEST.Text", WORD.lower(), 7)
# A Windows program that begins with the word. So it fits only when clamscan takes the program out.
PROGRAM_RULE = rule("TEST.Program", "MZ" + WORD, 1, "0")
