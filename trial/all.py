import sys, time, traceback, resource
resource.setrlimit(resource.RLIMIT_AS, (2 << 30, 2 << 30))
from pypdfium2 import PdfDocument
from docproc import lost_parts
from docproc.pdf_copy import PdfCopy
JB = lost_parts.load_sheet.jbig2.check; UN = PdfCopy.unpacked
path = sys.argv[1]; name = path.rsplit("/", 1)[1]
d = PdfDocument(path); n = len(d); d.init_forms()
for p in range(int(sys.argv[2]) - 1, min(n, 3)):
    t = time.monotonic(); print("TRY", name, p + 1, flush=True)
    try: d[p]
    except Exception: print("NOPAGE", name, p + 1, flush=True); continue
    said = "good"; seen = {"jbig2": 0, "bytes": 0}
    def j(*a, _f=JB, **k): seen["jbig2"] += 1; return _f(*a, **k)
    def u(self, v, room, _f=UN):
        c = _f(self, v, room); seen["bytes"] += len(c); return c
    lost_parts.load_sheet.jbig2.check = j; PdfCopy.unpacked = u
    try: lost_parts.check(d, p)
    except Exception as e:
        f = traceback.extract_tb(e.__traceback__); f = [x for x in f if "docproc/docproc" in x.filename]
        said = "NOT SHOWN " + type(e).__name__ + " " + " ".join(f"{x.name}:{x.lineno}" for x in f[-3:])
    print(f"RESULT {name} {p + 1} {time.monotonic() - t:.2f} {said} jbig2={seen['jbig2']} bytes={seen['bytes']}", flush=True)
