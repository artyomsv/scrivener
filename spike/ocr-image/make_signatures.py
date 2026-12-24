"""Write own test signatures to /signatures: no official set, no real virus. Runs once as root.

plain       one loose signature file. It has no date
current     a link to "plain", as in part 04, section 20.4
fresh, old  only the dated header of a .cvd file, made now and 8 days ago. The age check reads this header.
            Such a file cannot be loaded, because only the makers of ClamAV can sign it
"""
import os
import time
from pathlib import Path

ROOT = Path("/signatures")


def header(made: int) -> bytes:
    """512 bytes. The layout is in libclamav/cvd.c."""
    day = time.strftime("%d %b %Y %H-%M +0000", time.gmtime(made))
    return f"ClamAV-VDB:{day}:1:1:1:{'0' * 32}:TEST:TEST:{made}".encode().ljust(512)


now = int(time.time())
for folder, name, data in (
    ("plain", "test.ndb", f"TEST.Marker:0:*:{b'TEST-VIRUS-MARKER'.hex()}\n".encode()),
    ("fresh", "test.cvd", header(now)),
    ("old", "test.cvd", header(now - 8 * 86400)),
):
    (ROOT / folder).mkdir()
    (ROOT / folder / name).write_bytes(data)
    print(folder, name, len(data), "bytes")
os.symlink("plain", ROOT / "current")
