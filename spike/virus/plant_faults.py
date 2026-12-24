"""Make broken copies of the official signature files: plant_faults.py <folder with the set> <new folder>

damaged  one bit in the content is different
forged   the same, and the MD5 in the header fits again, so only the signature of the makers is wrong
old      the official main.cvd alone. It is much older than 7 days
redated  the same file with the time of today in its header
"""
import hashlib
import sys
import time
from pathlib import Path

HEADER = 512
source, target = Path(sys.argv[1]), Path(sys.argv[2])


def write(folder: str, name: str, data: bytes) -> None:
  (target / folder).mkdir()
  (target / folder / name).write_bytes(data)


target.chmod(0o755)
daily = bytearray((source / "daily.cvd").read_bytes())
daily[len(daily) // 2] ^= 1
write("damaged", "daily.cvd", bytes(daily))
fields = bytes(daily[:HEADER]).split(b":")
fields[5] = hashlib.md5(daily[HEADER:]).hexdigest().encode()
header = b":".join(fields)
assert len(header) == HEADER
write("forged", "daily.cvd", header + bytes(daily[HEADER:]))

main = (source / "main.cvd").read_bytes()
fields = main[:HEADER].split(b":")
made = int(fields[8])
print(f"main.cvd was made {(time.time() - made) / 86400:.0f} days ago")
assert time.time() - made > 8 * 86400
write("old", "main.cvd", main)
fields[8] = str(int(time.time()) - 3600).encode().ljust(len(fields[8]))
header = b":".join(fields)
assert len(header) == HEADER
write("redated", "main.cvd", header + main[HEADER:])
