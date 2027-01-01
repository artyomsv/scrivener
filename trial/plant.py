import pathlib, re, shutil, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
L, S, C, J = "lost_parts", "load_sheet", "pdf_copy", "jbig2"
B = "            raise Broken\n"
FAULTS = [
 ('no limit of parts', 'lost_parts', '        for _ in range(MAX_PARTS):\n            if not self._todo:', '        while True:\n            if not self._todo:'),
 ('pattern without its kind of paint is good', 'lost_parts', '_OF_PATTERN = (b"/PaintType", ', '_OF_PATTERN = ('),
 ('missing object of a pattern', 'lost_parts', 'return (self._copy.there(entries[name]) for', 'return (entries[name] for'),
 ('lists in a list are not followed', 'pdf_copy', '                todo += [part for part in one if not isinstance(part, bytes)]\n', '                pass\n'),
 ('lists in the words are not followed', 'pdf_copy', '                todo += [part for name, part in one.items() if name not in _NOT_DRAWN]\n', '                pass\n'),
 ('a missing state is good', 'lost_notes', 'copy.get(copy.there(note.get(b"/AS")))', 'copy.get(note.get(b"/AS"))'),
 ('only a whole limit is read', 'lost_notes', 'return int(float(value)) if', 'return int(value) if value.isdigit() else 0 if'),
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
    if old and old not in text: return f"PLANT ODD   {name}: {text.count(old)} places"
    path.write_text(text.replace(old, new) if old else text)
    try:
        out = subprocess.run([sys.executable, "-B", "-m", "pytest", "-p", "no:cacheprovider", "tests/test_lost_parts.py", "tests/test_load_sheet.py", "tests/test_lost_notes.py", "-q", "--tb=line", "-rf"],
            cwd=base, env={"PYTHONPATH": str(base), "PATH": "/usr/local/bin:/usr/bin:/bin", "TMPDIR": "/tmp"}, capture_output=True, text=True, timeout=900).stdout
    except subprocess.TimeoutExpired:
        return f"PLANT TIME  {name}"
    shutil.rmtree(base.parent)
    rows = [x for x in out.splitlines() if x.startswith(("FAILED", "ERROR"))]
    red = sorted({x.split("::", 1)[1].split(" - ")[0] if "::" in x else x for x in rows})
    why = [x for x in out.splitlines() if x.startswith("/tmp/plant") or x.startswith("E  ")][:2]
    more = f" and {len(red) - 4} more" if len(red) > 4 else ""
    return f"PLANT {'RED  ' if red else 'GREEN'} {name} -> {'; '.join(red[:4])}{more} | {out.splitlines()[-1] if out else 'none'} | {' '.join(w.split('/')[-1] for w in why)}"
with ThreadPoolExecutor(4) as pool:
    for line in pool.map(run, enumerate([("nothing planted", L, "", ""), *FAULTS])): print(line[:600], flush=True)
