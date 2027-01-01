import pathlib, re, shutil, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
L, S, C, J, N, X, P = "lost_parts", "load_sheet", "pdf_copy", "jbig2", "lost_notes", "fax", "pdf_shapes"
D = "pdf_data"
B = "            raise Broken\n"
FAULTS = [
 ("look: nobody looks at it before the form is read", N, 'if before.words(words[b"/AP"]).get(b"/N") is None:', "if False:"),
 ("look: a list without a look is good", N, 'if before.words(words[b"/AP"]).get(b"/N") is None:', 'if before.words(words[b"/AP"]) is None:'),
 ("look: the copy comes after the form is read", "image_worker", "    before = lost_parts.copy_of(document)\n    # Else the values of form fields are missing. PDFium has no engine for scripts.\n    document.init_forms()\n    sheet = document[page - 1]\n", "    document.init_forms()\n    sheet = document[page - 1]\n    before = lost_parts.copy_of(document)\n"),
 ("content: an empty list is good", L, "if not contents and", 'if b"/Contents" not in words and'),
 ("button: an empty name is good", N, "not has_name or", '_of_field(copy, field, b"/T") is None or'),
 ("table of colours made of a table", P, "/Indexed {_BASE} whole", "/Indexed {SPACE} whole"),
 ("pattern made of a pattern", P, "/Pattern {_BASE}|indexed", "/Pattern {SPACE}"),
 ("pen without a line", P, '"threes": 3, "pens": 1', '"threes": 3'),
]
OUT = []
def run(job):
    number, (name, file, old, new) = job
    base = pathlib.Path(f"/tmp/plant/{number}/docproc")
    shutil.copytree("/test/docproc", base, ignore=shutil.ignore_patterns("__pycache__", ".*cache"))
    for one in ("testdata", "job-contract", "vault-crypto"):
        (base.parent / one).symlink_to(f"/test/{one}")
    path = base / "docproc" / f"{file}.py"
    text = path.read_text()
    if old and text.count(old) != 1: return f"PLANT ODD   {name}: {text.count(old)} places"
    path.write_text(text.replace(old, new) if old else text)
    try:
        out = subprocess.run([sys.executable, "-B", "-m", "pytest", "-p", "no:cacheprovider", "tests/test_lost_parts.py", "tests/test_load_sheet.py", "tests/test_lost_notes.py", "tests/test_lost_words.py", "tests/test_fax.py", "tests/test_good_shapes.py", "tests/test_pdf_shapes.py", "tests/test_pdf_data.py", "tests/test_colours.py", "-q", "--tb=line", "-rf"],
            cwd=base, env={"PYTHONPATH": str(base), "PATH": "/usr/local/bin:/usr/bin:/bin", "TMPDIR": "/tmp"}, capture_output=True, text=True, timeout=1500).stdout
    except subprocess.TimeoutExpired:
        return f"PLANT TIME  {name}"
    shutil.rmtree(base.parent)
    rows = [x for x in out.splitlines() if x.startswith(("FAILED", "ERROR"))]
    red = sorted({x.split("::", 1)[1].split(" - ")[0] if "::" in x else x for x in rows})
    why = [x for x in out.splitlines() if x.startswith("/tmp/plant") or x.startswith("E  ")][:2]
    more = f" and {len(red) - 4} more" if len(red) > 4 else ""
    return f"PLANT {'RED  ' if red else 'GREEN'} {name} -> {'; '.join(red[:4])}{more} | {out.splitlines()[-1] if out else 'none'} | {' '.join(w.split('/')[-1] for w in why)}"
with ThreadPoolExecutor(4) as pool:
    for line in pool.map(run, enumerate([("nothing planted", L, "", ""), *FAULTS[int(sys.argv[1]) :: 2]])): print(line[:600], flush=True)
