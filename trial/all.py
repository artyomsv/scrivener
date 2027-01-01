import sys, time, traceback, resource
resource.setrlimit(resource.RLIMIT_AS, (2 << 30, 2 << 30))
from pypdfium2 import PdfDocument
from docproc import lost_parts, pdf_shapes as ps
NOTE = []
f = ps._inside
def g(copy, value, shape):
    try: return f(copy, value, shape)
    except Exception:
        v = copy._find(value)[0]; NOTE.append(f"{shape[:40]} | {str(v)[:330]}")
        if isinstance(v, dict):
            for n in shape.split("|"):
                if n in ps._ROWS: NOTE.append(f"strange {sorted(k for k in v.keys() - ps._ROWS[n].rows.keys() if not ps._PRIVATE.fullmatch(k))} lacks {sorted(ps._ROWS[n].needed - v.keys())}")
        raise
ps._inside = g
path = sys.argv[1]; name = path.rsplit("/", 1)[1]
d = PdfDocument(path); n = len(d); B = lost_parts.copy_of(d); d.init_forms()
for p in range(int(sys.argv[2]) - 1, min(n, 3)):
    t = time.monotonic(); print("TRY", name, p + 1, flush=True)
    try: d[p]
    except Exception: print("NOPAGE", name, p + 1, flush=True); continue
    said = "good"; NOTE.clear()
    try: lost_parts.check(d, p, B)
    except Exception as e:
        x = [x for x in traceback.extract_tb(e.__traceback__) if "docproc/docproc" in x.filename]
        b = e.__traceback__
        while b.tb_next: b = b.tb_next
        for _ in range(1):
            for n in ("font", "words", "named", "look", "name"):
                if n in b.tb_frame.f_locals: NOTE.append(n + "=" + str(b.tb_frame.f_locals[n])[:500])
        said = "NOT SHOWN " + type(e).__name__ + " " + " ".join(f"{y.name}:{y.lineno}" for y in x[-3:]) + " ## " + " ## ".join(NOTE)
    print(f"RESULT {name} {p + 1} {time.monotonic() - t:.2f} {said}", flush=True)
