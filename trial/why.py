import sys, io, re
from pypdfium2 import PdfDocument
from docproc import lost_parts as L, load_sheet as S
from docproc.pdf_copy import *
name = sys.argv[1]
d = PdfDocument(name); d.init_forms()
try: d[0]
except Exception: pass
print("WHY", name.rsplit("/", 1)[1], len(d))
def cut(x): return str(x)[:260]
f = L._Parts._follow
def follow(self, content, lists, depth):
    try: return f(self, content, lists, depth)
    except Broken:
        n, dr = names_in(content); c = self._copy
        print("  follow", depth, {k: cut(v) for k, v in dr.items()}, "own", cut(c.get(lists.own)), "page", cut(c.get(lists.page)))
        for m in list(dr.values())[:3]:
            for x in list(m)[:2]:
                at = content.find(x + b" "); print("   ", content[max(at - 60, 0):at + 60])
        raise
L._Parts._follow = follow
g = L.lost_notes.look_of
def note(c, n):
    try: return g(c, n)
    except Broken: print("  note", cut(n)); raise
L.lost_notes.look_of = note
h = L._Parts._content
def content(self, v):
    try: return h(self, v)
    except Broken:
        w, s = self._copy._find(v); n = int(w.get(b"/Length", b"0")) if isinstance(w, dict) else 0
        print("  content", v, cut(w), s, self._copy.content[s:s + 30] if s else "", self._copy.content[s + n - 30:s + n] if s else ""); raise
L._Parts._content = content
k = S._load = S.check
def chk(copy, pictures, fonts):
    try: return k(copy, pictures, fonts)
    except Broken:
        for p in pictures[:4]:
            w, s = copy._find(p); n = int(w.get(b"/Length", b"0")); print("  picture", cut(w), s, copy.content[s:s + 24], copy.content[s + n - 24:s + n])
        for p, x in list(fonts.items())[:6]: print("  font", x, cut(copy.words(p)))
        raise
S.check = chk
try: L.check(d, 0); print("  good")
except Exception as e: print("  ", repr(e))
