import pathlib, re, shutil, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
L, S, C, J = "lost_parts", "load_sheet", "pdf_copy", "jbig2"
B = "            raise Broken\n"
FAULTS = [
 # the reading of 27.12.2026 missed these
 ("missing object of a pattern", L, 'return (self._there(entries[name]) for', "return (entries[name] for"),
 ("number of leaves is not compared", L, "if todo or len(found) != pages:", "if todo:"),
 ("jbig2: nothing draws", J, "or not (_DRAWS & {*kinds} or _END_OF_PAGE in kinds)", ""),
 ("no limit of parts", L, "        for _ in range(MAX_PARTS):\n", "        while True:\n"),
 ("predictor in content", C, '            if self.words(one).get(b"/Predictor", b"1") != b"1":\n                raise Broken\n', "            pass\n"),
 ("resources from the list above", L, 'resources = words.get(b"/Resources", resources)', 'resources = words.get(b"/Resources")'),
 ("number of objects on the test page", S, "    if pdfium.FPDFPage_CountObjects(sheet) != len(pictures) + len(fonts):\n        raise Broken\n", ""),
 # fonts
 ("fonts are not looked at", L, "            self._font(one, lists, depth)\n", "            pass\n"),
 ("font: a missing name is good", L, "missing <= _HELVETICA)", "True)"),
 ("font: Helvetica is a fault", L, "missing <= _HELVETICA)", "False)"),
 ("font: missing objects are good", L, '                if name != b"/ToUnicode":  # It is only for the text.\n                    self._there(one)\n', "                pass\n"),
 ("font: the text map must be there", L, 'if name != b"/ToUnicode":', "if True:"),
 ("font: inner font is not followed", L, 'parts = [font, *(self._copy.words(self._there(one)) for one in inner)]', "parts = [font]"),
 ("font: file is not unpacked", L, "for one in files + [one", "for one in [one"),
 ("font: map is not unpacked", L, "for one in files + [one for one in maps if self._copy.is_stream(one)]:", "for one in files:"),
 ("font: PDFium may take another one", S, "if has_file and pdfium.FPDFFont_GetIsEmbedded(font) != 1:", "if False:"),
 # pictures
 ("deflate rows are not counted", S, "        check_inflated(data,", "        (data,"),
 ("plain rows are not counted", S, "        if there < _size(copy, words):\n            raise Broken\n", ""),
 ("lzw rows are not counted", S, "elif last is None or last in _LZW:", "elif last is None:"),
 ("fax end is not looked for", S, '        _check_fax(data, copy.number(words.get(b"/Height")))\n', "        pass\n"),
 ("fax: a sign between two steps is lost", S, "bits = rest + _bits", "bits = _bits"),
 ("png byte of a row is not counted", S, "return size + -(-size // row)", "return size"),
 ("colours are not counted", S, "* _colours(copy, words)", "* 1"),
 ("picture: check sum is not compared", C, "if unpacker.eof and len(said) == 4", "if enough is None and unpacker.eof and len(said) == 4"),
 ("picture: the word for the end is needed", C, "if seen < enough if enough is not None else not unpacker.eof:", "if not unpacker.eof or seen < (enough or 0):"),
 ("picture: no end of a bomb", C, "        if seen > size + _STEP:\n            return  # The rest is behind the last row. It could be endless.\n", ""),
 ("false head of jpeg 2000", S, "    at = _start_of_jpx(data)\n", "    at = data.find(_START_OF_JPX)\n"),
 ("bytes before a jpeg", S, 'data.find(b"\\xff\\xd8")', "0"),
 # notes, lists, depth
 ("missing note is good", L, "self._note(self._copy.words(self._there(note)), lists)", "self._note(self._copy.words(note), lists)"),
 ("missing list of notes is good", L, 'self._there(words.get(b"/Annots"))', 'words.get(b"/Annots")'),
 ("missing look is good", L, 'look = self._there(self._copy.words(self._there(note.get(b"/AP"))).get(b"/N"))', 'look = self._copy.words(note.get(b"/AP")).get(b"/N")'),
 ("hidden notes count", L, 'if self._copy.number(note.get(b"/F", b"0")) & _HIDDEN:', "if False:"),
 ("list of the page is not used", L, 'whose = page if self._copy.get(own.get(kind)) in (None, b"null") else own', "whose = own"),
 ("list of the page is always used", L, 'whose = page if self._copy.get(own.get(kind)) in (None, b"null") else own', "whose = page"),
 ("no limit of depth", L, " or depth > MAX_DEPTH", ""),
 # the reading of 31.12.2026
 ("a font hides the next one", S, 'b" q BT /F%d 1 Tf <0020> Tj ET Q"', 'b" BT /F%d 1 Tf <0020> Tj ET"'),
 ("a form is looked at once, not for each own list", L, "_number(lists.own), ", "0, "),
 ("a form is looked at once, not for each list of a page", L, "_number(lists.page))", "0)"),
 ("a form is not looked at again when it is deeper", L, "self._seen.get(place, -1) >= depth", "place in self._seen"),
 ("a letter takes the list of the page", L, "own = self._own(font, lists.own)", "own = self._own(font, lists.page)"),
 ("the list of the parent is not taken", L, "self._own(self._copy.words(value), lists.own)", "self._own(self._copy.words(value), None)"),
 ("a font of a state is good", L, '            if self._copy.items(state.get(b"/Font")):\n                raise Broken\n', ""),
 ("a lost tick is good", L, "if state != _OFF or (not", "if (not"),
 ("a note without a look is good", L, " or (not looks and self._needs_a_look(kind, note))", ""),
 ("the state is not read", L, "            state = self._state(note)\n", "            state = next(iter(looks), _OFF)\n"),
 ("the value is no state", L, '(note.get(b"/AS"), note.get(b"/V"), above.get(b"/V"))', '(note.get(b"/AS"), above.get(b"/V"))'),
 ("the value above is no state", L, '(note.get(b"/AS"), note.get(b"/V"), above.get(b"/V"))', '(note.get(b"/AS"), note.get(b"/V"))'),
 ("a text is no state", L, 'return b"/" + state[1:]', "return state"),
 ("only one list above is read for a value", L, "        for _ in range(MAX_DEPTH):\n            if self._is_value(note.get(b\"/V\")):\n                return True\n            note = self._copy.words(note.get(b\"/Parent\"))\n            if not note:\n                return False\n        raise Broken\n", "        above = self._copy.words(note.get(b\"/Parent\"))\n        return self._is_value(note.get(b\"/V\")) or self._is_value(above.get(b\"/V\"))\n"),
 ("a list is no value", L, "return found not in (*_NOTHING", "return isinstance(found, bytes) and found not in (*_NOTHING"),
 ("an empty list is a value", L, "(*_NOTHING, _OFF, [])", "(*_NOTHING, _OFF)"),
 ("a stream is no value", L, "            return self._copy.is_stream(value)\n", "            return False\n"),
 ("a signature is a value", L, "            return self._copy.is_stream(value)\n", "            return True\n"),
 ("a value that is not there is good", L, "found = self._copy.get(self._there(value))", "found = self._copy.get(value)"),
 ("a typed text without a look is good", L, 'if kind == b"/FreeText" and', "if False and"),
 ("a made look of a typed text is good", L, "is_made = _MADE in note or", "is_made ="),
 ("a typed note without a text is lost", L, " and any(map(self._is_value, texts))", ""),
 ("jbig2: a part behind the end is good", J, "        if kinds and kinds[-1] in (_END_OF_PAGE, _END_OF_FILE) and kind != _END_OF_FILE:\n            raise Broken\n", ""),
 ("jbig2: the end of the file is no end", J, "in (_END_OF_PAGE, _END_OF_FILE)", "in (_END_OF_PAGE,)"),
 ("jbig2: the end of the file is a fault", J, " and kind != _END_OF_FILE", ""),
 ("fax: rows with a sign are not counted", S, "        rows -= bits.count(_END_OF_LINE)\n", ""),
 ("fax: zeros are slow", S, "bits.count(_END_OF_LINE)", 'len(re.findall("0{11,}1", bits))'),
 ("a remark hides a missing name", C, '_GAP = rb"(?:[" + _SPACE + rb"]++|%[^\\r\\n]{0,200}+[\\r\\n]){1,9}+"', '_GAP = rb"[" + _SPACE + rb"]+"'),
 ("a remark has no limit", C, "{0,200}+", "*+"),
 ("remarks have no limit", C, "{1,9}+", "{1,20000}+"),
 # jbig2 and content
 ("jbig2: two pages", J, "kinds.count(_PAGE) != 1", "kinds.count(_PAGE) < 1"),
 ("jbig2: missing parts are good", J, "if None in found or ", "if "),
 ("jbig2: letters need no shapes", J, "_NEEDS.get(kind) not in {None, *found} or ", ""),
 ("jbig2: zeros at the end", J, 'data.rstrip(b"\\0\\r\\n")', 'data.rstrip(b"\\r\\n")'),
 ("a sum of 0 is a fault", C, "not in (0, check)", "!= check"),
 ("base 85 needs its end", C, 'b"~>", needs_end=is_last', 'b"~>", needs_end=True'),
 ("base 85 never needs its end", C, 'b"~>", needs_end=is_last', 'b"~>", needs_end=False'),
 # the 21 of the first trial
 ("jbig2 is not checked", S, "        jbig2.check(data, *shared[:1])\n", "        pass\n"),
 ("shared part is not checked", S, "*shared[:1]", ""),
 ("missing name is good", L, "            if missing and not", "            if False and not"),
 ("patterns are not followed", L, 'for one in used(b"/Pattern"):', "for one in ():"),
 ("group masks are not followed", L, "            if isinstance(mask, dict):\n", "            if False:\n"),
 ("letters are not followed", L, "                self._part(letter, _Lists(own, own), depth + 1)\n", "                pass\n"),
 ("picture masks are not followed", L, "todo += [mask for mask in masks", "todo += [mask for mask in ()"),
 ("inner pictures are not checked", L, "if parts.has_inner_pictures and", "if False and"),
 ("missing content is good", L, 'self._there(words.get(b"/Contents"))', 'words.get(b"/Contents")'),
 ("pixels are not counted", S, "for width, height in sizes) > most:", "for width, height in sizes) < 0:"),
 ("only the words of the pdf give the size", S, "sizes.append(", "print("),
 ("pictures are not loaded", S, "        if _is_lost(picture):\n            raise Broken\n", ""),
 ("content has no shared room", L, "        self._room -= len(content)\n", ""),
 ("all pages count", L, "        return found[page]", "        return found[-1]"),
 ("cut content is good", C, "else not unpacker.eof:", "else False:"),
 ("flushed content is a fault", C, "flushed = enough is None and data.endswith(_FLUSHED)", "flushed = False"),
 ("flush sign is enough", C, 'part = unpacker.decompress(_END if flushed else b"") + unpacker.flush()', "part = unpacker.flush()\n            if flushed:\n                return"),
 ("check sum is not compared", C, "len(said) == 4", "len(said) == 5"),
 ("bomb has no limit", C, "        if size > room:\n            raise Broken\n        parts", "        parts"),
]
OUT = []
AGAIN = {"a form is looked at once, not for each own list", "a form is looked at once, not for each list of a page", "a text is no state", "a font hides the next one"}  # the other 87 were red in the run before
FAULTS = [one for one in FAULTS if one[0] in AGAIN]
assert len(FAULTS) == 4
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
        out = subprocess.run([sys.executable, "-B", "-m", "pytest", "-p", "no:cacheprovider", "tests/test_lost_parts.py", "tests/test_load_sheet.py", "-q", "--tb=line", "-rf"],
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
