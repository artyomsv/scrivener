import pathlib, shutil, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
G, W, I, O, L = "grey_box", "image_worker", "page_image", "ocr", "lost_parts"
LIMIT = "if covered * 100 > MAX_PERCENT * shown.width * shown.height:"
DRAWN = "    drawn = reduce(ImageChops.lighter, map(ImageChops.difference, grey, white))\n"
FAULTS = [
 ("nothing planted", G, "", ""),
 ("limit: it is left out", G, LIMIT, "if False:"),
 ("limit: exactly 5% is too much", G, LIMIT, LIMIT.replace(">", ">=")),
 ("area: only the first broken picture is measured", G, "(number, box)", '(number, box if number == broken[0] else box.replace(b"\\n\\xff\\n", b"\\n%c\\n" % GREY))'),
 ("mark: the worker loses it", W, "return picture, turned, True", "return picture, turned, False"),
 ("mark: the taker of the answer loses it", I, 'value["turned"], value["unsure"]\n', 'value["turned"], False\n'),
 ("mark: the page set loses it", O, '"unsure": image.unsure', '"unsure": False'),
 ("mark: a page that nobody can draw is sure", O, "1, 1, 0, unsure=True", "1, 1, 0, unsure=False"),
 ("box: it is not drawn", G, "    return picture\n", "    return joined(white)\n"),
 ("place not known: the page is shown", L, "broken & parts.without_box or parts.changes_colours", "parts.changes_colours"),
 ("place not known: only the mask of a state is forgotten", L, "_Lists(lists.page, lists.page, False)", "_Lists(lists.page, lists.page, True)"),
 ("state: nobody looks at it", L, "broken & parts.without_box or parts.changes_colours", "broken & parts.without_box"),
 ("state: the mode is not seen", L, "modes - _PLAIN_MODES or any", "any"),
 ("state: the functions are not seen", L, "modes - _PLAIN_MODES or any(one not in _NO_CHANGE for one in changes)", "modes - _PLAIN_MODES"),
 ("state: only /TR is seen", L, '(b"/TR", b"/TR2")', '(b"/TR",)'),
 ("state: only /TR2 is seen", L, '(b"/TR", b"/TR2")', '(b"/TR2",)'),
 ("state: Darken counts as good", L, 'b"/Compatible", b"/Multiply"', 'b"/Compatible", b"/Multiply", b"/Darken"'),
 ("state: Multiply is refused", L, 'b"/Compatible", b"/Multiply"', 'b"/Compatible"'),
 ("state: Identity counts as a change", L, '(b"/Identity", b"/Default")', '(b"/Default",)'),
 ("state: the one of a note is not seen", L, "            self._see_state(note)\n", ""),
 ("state: the one of a gradient is not seen", L, '            self._see_state(self._copy.words(value).get(b"/ExtGState"))\n', ""),
 ("state: the one of a page or form is not seen", L, "            self._see_state(one)\n", ""),
 ("box: the page can change its colour", G, 'b"[/CalGray << /WhitePoint [0.9505 1 1.089] >>]"', 'b"/DeviceGray"'),
 ("nobody sees the box: the page is shown", G, "if not covered or clear * 2 < covered:", "if False:"),
 ("one more fault: the page is shown", G, "if lost_parts.check(document, page, copy):", "if False:"),
 ("joined: only the joined picture is measured, as before", G, DRAWN, "    drawn = shown\n"),
 ("joined: only the first drawing is measured", G, DRAWN, DRAWN.replace("grey, white", "grey[:1], white[:1]")),
 ("joined: only the last drawing is measured", G, DRAWN, DRAWN.replace("grey, white", "grey[-1:], white[-1:]")),
 ("joined: a box that it hides is good", G, "if any(_steps(ImageChops.subtract(drawn, shown))[_NEAR + 1 :]):", "if False:"),
 ("joined: what it hides does not count for the area", G, "covered = sum(_steps(drawn)[1:])", "covered = sum(_steps(shown)[1:])"),
 ("joined: the fields without a form are not drawn", W, "if _has_lost_field(document, sheet):", "if False:"),
 ("mask: its picture is not broken", L, "broken = parts.with_owners(load_sheet.check(copy, list(parts.pictures), parts.fonts))", "broken = load_sheet.check(copy, list(parts.pictures), parts.fonts)"),
]
TESTS = ["tests/test_grey_box.py", "tests/test_page_image.py", "tests/test_ocr.py", "tests/test_page_text.py", "tests/test_lost_parts.py", "tests/test_load_sheet.py"]
def run(job):
    number, (name, file, old, new) = job
    base = pathlib.Path(f"/tmp/plant/{number}/docproc")
    shutil.copytree("/test/docproc", base, ignore=shutil.ignore_patterns("__pycache__", ".*cache"))
    for one in ("testdata", "job-contract", "vault-crypto"):
        (base.parent / one).symlink_to(f"/test/{one}")
    path = base / "docproc" / f"{file}.py"
    text = path.read_text()
    if old and text.count(old) != 1: return f"PLANT ODD   {name}: {text.count(old)} places"
    text = text.replace(old, new) if old else text
    path.write_text(text)
    try:
        out = subprocess.run([sys.executable, "-B", "-m", "pytest", "-p", "no:cacheprovider", *TESTS, "-q", "--tb=line", "-rf"],
            cwd=base, env={"PYTHONPATH": str(base), "PATH": "/usr/local/bin:/usr/bin:/bin", "TMPDIR": "/tmp"}, capture_output=True, text=True, timeout=1500).stdout
    except subprocess.TimeoutExpired:
        return f"PLANT TIME  {name}"
    shutil.rmtree(base.parent)
    red = [x[:230] for x in out.splitlines() if x.startswith(("FAILED", "ERROR"))]
    last = out.splitlines()[-1] if out else "none"
    return "\n".join([f"PLANT {'RED  ' if red else 'GREEN'} {name} | {last}", *(f"    {x}" for x in red[:30]), *([f"    and {len(red) - 30} more"] if len(red) > 30 else [])])
with ThreadPoolExecutor(4) as pool:
    for line in pool.map(run, enumerate(FAULTS)): print(line, flush=True)
