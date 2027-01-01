import pathlib, re, shutil, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
L, S, C, J, N, X, P = "lost_parts", "load_sheet", "pdf_copy", "jbig2", "lost_notes", "fax", "pdf_shapes"
D = "pdf_data"
B = "            raise Broken\n"
FAULTS = [
 ("list: a mix can have another length", P, "Gamma=three Matrix=nine", "Gamma=three Matrix=numbers"),
 ("list: one tone for three colours is good", P, "Gamma=three Matrix=nine", "Gamma=number|three Matrix=nine"),
 ("list: three tones for a grey are good", P, "BlackPoint=three Gamma=number\"", "BlackPoint=three Gamma=number|three\""),
 ("list: height of letters has any length", P, '"threes": 3', '"threes": 1'),
 ("list: three functions for a state are good", P, '"transfers": f"{_FUNCTION} {_FUNCTION} {_FUNCTION} {_FUNCTION}"', '"transfers": f"{_FUNCTION} *"'),
 ("matte: it is not counted", P, '"picture": _check_matte, ', ''),
 ("matte: an empty one is good", P, "if matte is not None and", "if copy.items(matte) and"),
 ("gradient: colour around it is not counted", P, '(many if b"/Background" in words else 0)', 'len(copy.items(words.get(b"/Background")))'),
 ("gradient: an empty colour around it is good", P, '(many if b"/Background" in words else 0)', '(many if copy.items(words.get(b"/Background")) else 0)'),
 ("state: its functions are not counted", P, '"state": _check_transfer, ', ''),
 ("state: only the first function counts", P, "if any(_sizes(copy, one) != (2, 1) for one in every if", "if any(_sizes(copy, one) != (2, 1) for one in every[:1] if"),
 ("state: outputs are not counted", P, "_sizes(copy, one) != (2, 1)", "_sizes(copy, one)[0] != 2"),
 ("state: inputs are not counted", P, "_sizes(copy, one) != (2, 1)", "_sizes(copy, one)[1] != 1"),
 ("mask: its function is not counted", P, "    _check_transfer(copy, words)\n    if b", "    if b"),
 ("mask: colour behind it is not counted", P, " or len(copy.items(words[b\"/BC\"])) != colours(copy, space)", ""),
 ("mask: colour behind it has any kind", P, "kind not in _BEHIND or ", ""),
 ("mask: a group without a colour is good", P, "kind not in _BEHIND or len", "kind is not None and len"),
 ("list: true can be a reference", P, 'found[:1] in (b"/", b"t", b"f")', 'found[:1] == b"/"'),
 ("font: map to unicode does not count, one byte", P, " FontDescriptor=look ToUnicode=unicode|/Identity-H|/Identity-V", " FontDescriptor=look ToUnicode=any"),
 ("font: map to unicode does not count, two bytes", P, "DescendantFonts!=inner ToUnicode=unicode|/Identity-H|/Identity-V", "DescendantFonts!=inner ToUnicode=any"),
 ("font: map to unicode has no end", L, "            pdf_data.check_end_of_map(self._content(letters))\n", "            pass\n"),
 ("font: no end is looked for in any map", D, 'if b"endcmap" not in data', "if False"),
 ("font: a name for the map is always good", L, "elif letters is not None and not has_file:", "elif False:"),
 ("font: a name for the map is never good", L, "elif letters is not None and not has_file:", "elif letters is not None:"),
 ("table unicode: kinds are not looked at", P, "CMapName=name CIDSystemInfo=system WMode=0|1 UseCMap=any", "CMapName=any CIDSystemInfo=any WMode=any UseCMap=any"),
 ("tile: it needs no colour", L, "        if not any(len(one) == 2 and one[0] == b\"/Pattern\" for one in spaces):\n            raise Broken\n", ""),
 ("tile: a pattern without its kind is enough", L, "len(one) == 2 and one[0]", "one[:1] and one[0]"),
 ("tile: each tile needs a colour", L, 'self._copy.words(value)[b"/PaintType"]) == b"1"', 'self._copy.words(value)[b"/PaintType"]) == b"0"'),
 ("field: MK is not looked at", P, "AP=dict MK=marks", "AP=dict MK=any"),
 ("table marks: colours have any length", P, "BC=none|one|three|four BG=none|one|three|four", "BC=numbers BG=numbers"),
 ("table marks: each turn is good", P, "R=0|90|180|270|360", "R=number"),
 ("table marks: texts and pictures do not count", P, "CA=text\"\n    \" RC=text AC=text I=stream RI=stream IX=stream IF=fit TP=whole", "CA=any\"\n    \" RC=any AC=any I=any RI=any IX=any IF=any TP=any"),
 ("table fit: it is not looked at", P, "SW=name S=name A=two FB={_BOOL}", "SW=any S=any A=any FB=any"),
 ("field: first line of a list does not count", P, "TI=whole I=numbers", "TI=any I=any"),
 ("field: DA can be a name", P, "DA=text Ff", "DA=text|name Ff"),
 ("field: a colour needs no name of the field", N, 'has_text or b"/MK" in field', "has_text"),
 ("field: a list without a value needs nothing", N, "has_text = is_list or _is_value(copy, value)", "has_text = _is_value(copy, value)"),
 ("field: it needs no name", N, '_of_field(copy, field, b"/T") is None or ', ""),
 ("field: without a form it needs no look", N, " or (not form and look is None)", ""),
 ("field: without a form it is never good", N, "(not form and look is None)", "not form"),
 ("field: DA of the form is not read", N, 'form.get(b"/DA") if words is None else words', "words"),
 ("field: only DA of the form is read", N, 'form.get(b"/DA") if words is None else words', 'form.get(b"/DA")'),
 ("field: DA needs no font", N, "if len(names) != 1 or names", "if names"),
 ("field: the form can lack the font", N, " or names - fonts.keys() - HELVETICA", ""),
 ("field: Helvetica is not known", N, "names - fonts.keys() - HELVETICA", "names - fonts.keys()"),
 ("field: its font is not looked at", L, "            if font is not None:\n                self._font(font, lists, 0)\n", "            _ = font\n"),
 ("list: a value that it lacks is good", N, "        _check_choice(copy, field, value)\n", "        pass\n"),
 ("list: a closed one is like an open one", N, " & _CLOSED_LIST or not", " & 0 or not"),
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
    for line in pool.map(run, enumerate([("nothing planted", L, "", ""), *FAULTS[int(sys.argv[1]) :: 6]])): print(line[:600], flush=True)
