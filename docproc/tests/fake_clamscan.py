"""Stands for clamscan. It prints the file "answer" beside the folder of the signatures."""

import os
import signal
import sys
import time
from pathlib import Path

if __name__ == "__main__":
    if sys.argv[2:] == ["--version"]:
        sys.stdout.write("ClamAV 0.0.1\n")
        sys.exit()
    folder = next(word for word in sys.argv if word.startswith("--database=")).partition("=")[2]
    assert folder.endswith("/")
    # A link can move during the scan. Then it would take files of two sets.
    assert Path(folder) == Path(folder).resolve()
    code, _, text = Path(folder).with_name("answer").read_text().partition("\n")
    marker, file = sys.argv[-2:]
    sys.stdout.write(text.format(marker=marker, file=file))
    sys.stdout.flush()
    if code.startswith("adds to "):
        with Path(folder, code.removeprefix("adds to ")).open("a") as changed:
            changed.write("TEST")
        code = "1"
    if code.startswith("adds and removes "):
        other = Path(folder, code.removeprefix("adds and removes "))
        other.write_text("TEST")
        other.unlink()
        code = "1"
    if code == "hangs":
        time.sleep(60)
    if code == "crashes":
        os.kill(os.getpid(), signal.SIGKILL)
    sys.exit(int(code))
