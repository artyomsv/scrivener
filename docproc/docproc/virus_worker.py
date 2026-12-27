"""Becomes clamscan (part 04, section 20.4). "main" starts it as a worker, with no key.

Its messages of faults go into the same pipe as its answers. "main" does not know them, so the scan is red:
without memory, for example, clamscan goes on with a part of the file and says OK.

python -m docproc.virus_worker <most bytes of memory> <word of clamscan>...
"""

import os
import resource
import sys

PROGRAM = "/usr/bin/clamscan"

if __name__ == "__main__":
    limit = int(sys.argv[1])
    resource.setrlimit(resource.RLIMIT_AS, (limit, limit))
    os.dup2(1, 2)
    os.execv(PROGRAM, [PROGRAM, *sys.argv[2:]])
