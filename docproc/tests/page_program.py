"""The program with the work of OCR for a page with a text layer, so it needs no engine.

ci/test-images.sh lays this file over docproc/__main__.py. The engine comes with artyomsv/scrivener#400.
"""

import os
import sys

from docproc.contract import Contract
from docproc.ocr import Engine, ocr_with
from docproc.page_image import make_page_image
from docproc.program import SCHEMAS, run

ENGINE = Engine("TEST-engine", "0", lambda file, page, languages, limits: None)
WORK = ocr_with(Contract(SCHEMAS), make_page_image, ENGINE)

sys.exit(run(os.environ, workers={"OCR": WORK}))
