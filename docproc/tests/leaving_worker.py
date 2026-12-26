"""A worker that leaves a process with a child in sessions of their own. tests/start.py runs it.

It prints the numbers of both.
"""

import subprocess
import sys

WAIT = "import time; time.sleep(30)"
CHILD = (
    "import subprocess, sys, time;"
    " child = subprocess.Popen([sys.executable, '-c', sys.argv[1]], start_new_session=True);"
    " print(child.pid, flush=True); time.sleep(30)"
)

if __name__ == "__main__":
    left = subprocess.Popen(
        [sys.executable, "-c", CHILD, WAIT], stdout=subprocess.PIPE, start_new_session=True
    )
    assert left.stdout is not None
    sys.stdout.write(f"{left.pid} {left.stdout.readline().decode()}")
