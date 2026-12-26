"""Starts docproc: "python -m docproc"."""

import os
import sys

from docproc.program import run

sys.exit(run(os.environ))
