import pathlib, re, shutil, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
L, S, C, J, N, X, P = "lost_parts", "load_sheet", "pdf_copy", "jbig2", "lost_notes", "fax", "pdf_shapes"
B = "            raise Broken\n"
TABLES = ("pages page lists content data packing form group picture tile run letter state cover simple drawn composed inside look letters map"
 " system profile measured sampled power joined program across between round mesh grid note field line").split()
LISTS = ("numbers two three four six box matrix names pens pairs areas ends border dash filters packings contents functions modes changes widths"
 " heights inner icc indexed ink inks calgray calrgb lab").split()
DROP = ['rule: streams inside are not unpacked', 'rule: a colour and its function are not compared', 'rule: inks and inputs are not compared', 'rule: colours of a gradient are not counted', 'default colours are not looked at', 'a drawn letter can be missing', 'a drawn font without letters is good', 'a row with another size is good']
ONLY = ('mesh: a part of a row is good','mesh: a triangle has one corner','mesh: a flag begins at a byte','ink: it can be made of a pattern','mesh: it can begin with a later piece','drawn font: no letters are good')
NEW = [
 ('packing: list and single value are not compared', 'pdf_shapes', '        _check_packings(copy, words)\n', '        pass\n'),
 ('packing: one list is enough', 'pdf_shapes', '        is_even = isinstance(filters, bytes) and isinstance(packings, dict)\n', '        is_even = True\n'),
 ('packing: two lists can have another length', 'pdf_shapes', '        is_even = len(filters) == len(packings)\n', '        is_even = True\n'),
 ('packing: empty words are refused too', 'pdf_shapes', '    if not any(copy.packings(words)):\n        return\n', ''),
 ('mesh: alone it is not unpacked', 'pdf_shapes', '            if copy.is_stream(one) and not name.startswith', '            if one is not value and copy.is_stream(one) and not name.startswith'),
 ('mesh: pieces are not counted', 'pdf_data', '        _check_mesh(copy, words, data)\n', '        pass\n'),
 ('mesh: rows of a grid are not counted', 'pdf_data', ' or len(data) < 2 * row or len(data) % row', ''),
 ('mesh: a part of a row is good', 'pdf_data', ' or len(data) % row', ''),
 ('mesh: the last piece can be cut', 'pdf_data', '    if at > end:\n        raise Broken\n', ''),
 ('mesh: it can begin with a later piece', 'pdf_data', '        if not at and not is_first:\n            raise Broken\n', ''),
 ('mesh: each piece is a first one', 'pdf_data', 'at += first if is_first else later', 'at += first'),
 ('mesh: a side counts twice', 'pdf_data', 'first - 4 * place - 2 * colour', 'first'),
 ('mesh: a flag begins at a byte', 'pdf_data', '(16 - at % 8 - flag)', '(16 - flag)'),
 ('mesh: a triangle has one corner', 'pdf_data', '        first = 3 * later\n', '        first = later\n'),
 ('drawn font: a width without a name is good', 'pdf_shapes', 'and at not in drawn for at', 'and False for at'),
 ('drawn font: the first name counts', 'pdf_shapes', '        drawn.discard(at)\n', ''),
 ('drawn font: a name for usual signs is good', 'pdf_shapes', 'Encoding!=letters CharProcs', 'Encoding=any CharProcs'),
 ('jpx: colours are not looked at', 'load_sheet', '            _check_colours_of_jpx(copy, words, _depths_of_jpx(data))\n', '            pass\n'),
 ('jpx: turned colours need no bits', 'load_sheet', 'is_changed = is_turned or has_hidden_colour or', 'is_changed = has_hidden_colour or'),
 ('jpx: a hidden colour needs no bits', 'load_sheet', 'is_changed = is_turned or has_hidden_colour or', 'is_changed = is_turned or'),
 ('jpx: other kinds of colour need no bits', 'load_sheet', ' or (many == 1 and space != b"/DeviceGray")', ''),
 ('jpx: three colours can be turned', 'load_sheet', ' or (is_turned and many != 1):', ':'),
 ('jpx: channels are not counted', 'load_sheet', 'len(depths) not in (many, many + 1) or ', ''),
 ('jpx: see-through grey is good', 'load_sheet', ' and len(depths) != 4:', ' and False:'),
 ('jpx: a plain mask is good', 'load_sheet', '    if copy.get(words.get(b"/ImageMask")) == b"true":\n        raise Broken\n    # One more', '    # One more'),
 ('jpx: own bits do not count for a table', 'load_sheet', '        good = own\n', '        good = good\n'),
 ('jpx: own bits do not count for a hidden colour', 'load_sheet', '    if has_hidden_colour and own != good:\n        raise Broken\n', ''),
 ('jpx: other colours of the page do not count', 'lost_parts', '                if others and load_sheet.needs_its_bits(self._copy, words):\n                    raise Broken\n', ''),
 ('jpeg: its end is not looked for', 'load_sheet', 'data.rfind(b"\\xff\\xd9") < data.rfind(b"\\xff\\xda")', 'False'),
 ('jpeg: any end is enough', 'load_sheet', 'data.rfind(b"\\xff\\xd9") < data.rfind(b"\\xff\\xda")', 'b"\\xff\\xd9" not in data'),
 ('function: numbers are not counted', 'pdf_data', 'if not 0 < bits <= len(data) * 8:', 'if bits <= 0:'),
 ('function: outputs are not counted', 'pdf_data', ' * (len(copy.items(words[b"/Range"])) // 2)', ''),
 ('function: size 0 is good', 'pdf_data', 'if not 0 < bits <= len(data) * 8:', 'if bits > len(data) * 8:'),
 ('program: it is not read', 'pdf_data', '        _check_program(data)\n', '        pass\n'),
 ('program: unknown words are good', 'pdf_data', '(word in _SIGNS or _NUMBER.fullmatch(word)) and ', ''),
 ('program: blocks are not counted', 'pdf_data', ' and open_ones[-1] == _BLOCKS.get(word, 0)', ''),
 ('program: it can be cut', 'pdf_data', 'if open_ones or at < 0:', 'if at < 0:'),
 ('program: it can be empty', 'pdf_data', 'if open_ones or at < 0:', 'if open_ones:'),
 ('program: no limit of blocks', 'pdf_data', ' and len(open_ones) < _MAX_DEPTH', ''),
 ('program: a second one is good', 'pdf_data', '(open_ones or not at) and ', ''),
 ('map: it needs no end', 'pdf_data', ' and b"endcmap" not in data', ' and False'),
 ('table of colours: it is not counted', 'pdf_shapes', '        if len(there) < has_all:\n            raise Broken\n', ''),
 ('table of colours: colours are not counted', 'pdf_shapes', '(copy.number(items[2]) + 1) * colours(copy, items[1])', 'copy.number(items[2]) + 1'),
 ('a row with another size is good', 'load_sheet', '(width * colours * bits + 7) // 8 != _row(copy, words)', 'False'),
 ('drawn font: no letters are good', 'pdf_shapes', '    return not letters or any(', '    return any('),
 ('text: signs behind a stroke count twice', 'pdf_copy', 'return _ESCAPED.sub(lambda found: found[0][1:], text[1:])', 'return text[1:]'),
 ('predictor: a row of LZW is not compared', 'load_sheet', '        if last:\n            _check_predictor(copy, words)\n', ''),
 ('predictor: TIFF with 2 or 4 bits is good', 'load_sheet', '        if ahead == 2 and bits not in (1, 8, 16):\n            raise Broken\n', ''),
 ('hidden colour of small pixels is good', 'load_sheet', 'if has_hidden_colour and bits in (b"1", b"2") and _colours(copy, words) > 1:', 'if False:'),
 ('default colour: numbers are not counted', 'lost_parts', '            if pdf_shapes.colours(self._copy, space) != _IN_PLACE[name]:\n                raise Broken\n', ''),
 ('default colour: a table is good', 'lost_parts', 'self._check(space, pdf_shapes.PLAIN_SPACE)', 'self._check(space, pdf_shapes.SPACE)'),
 ('default colour: only the list of the form counts', 'lost_parts', 'for one in (own, page)]\n        others', 'for one in (own,)]\n        others'),
 ('ink: inputs are not counted', 'pdf_shapes', '(2 * inks, colours(copy, items[2])) != _sizes(copy, items[3])', 'colours(copy, items[2]) != _outputs(copy, items[3])'),
 ('ink: outputs are not counted', 'pdf_shapes', '(2 * inks, colours(copy, items[2])) != _sizes(copy, items[3])', '2 * inks != _inputs(copy, items[3])'),
 ('ink: it can be made of a pattern', 'pdf_shapes', '"ink": f"/Separation name {PLAIN_SPACE}', '"ink": f"/Separation name {SPACE}'),
 ('gradient: functions are not counted', 'pdf_shapes', '        if found != [(takes, many)] and not is_split:\n            raise Broken\n', ''),
 ('gradient: inputs are not counted', 'pdf_shapes', '        takes = 4 if copy.get(words[b"/ShadingType"]) == b"1" else 2\n', '        takes = len(copy.items(copy.words(copy.items(function)[0]).get(b"/Domain")))\n'),
 ('gradient: a table of colours is good', 'pdf_shapes', '        if copy.get(copy.items(words[b"/ColorSpace"])[0]) == b"/Indexed":\n            raise Broken\n', ''),
 ('joined functions can differ', 'pdf_shapes', '        if [takes for takes, _ in every] != [2]:\n            raise Broken\n', ''),
 ('power: its range is not compared', 'pdf_shapes', ' or sizes.get(b"/Range", 2 * outputs) != 2 * outputs', ''),
 ('sampled: its decode is not compared', 'pdf_shapes', '            or sizes.get(b"/Decode", outputs) != outputs\n', ''),
 ('options of a field are not looked at', 'pdf_shapes', ' Opt=options', ' Opt=any'),
 ('map: an unknown name is good', 'pdf_shapes', '_MAP = "/H|/V|', '_MAP = "name|/H|/V|'),
]
OLD = [
 # General rules
 ("rule: a reference to nothing is good", C, "        if isinstance(value, Ref) and found in (None, b\"null\"):\n            raise Broken\n", ""),
 ("rule: only an empty object is good", C, "found in (None, b\"null\"):", "found is None:"),
 ("rule: only a missing object is good", C, "found in (None, b\"null\"):", "found == b\"null\":"),
 ("rule: a name by reference is good", P, "isinstance(value, Ref) and (found[:1] == b\"/\" or name == \"here\")", "isinstance(value, Ref) and name == \"here\""),
 ("rule: N of a function by reference is good", P, "(found[:1] == b\"/\" or name == \"here\")", "found[:1] == b\"/\""),
 ("rule: a value of another kind is good", P, "                if inner is not None:\n                    return inner\n    raise Broken\n", "                if inner is not None:\n                    return inner\n    return []\n"),
 ("rule: another plain value is good", P, "            if good and not is_odd:\n", "            if not is_odd:\n"),
 ("rule: an unknown word is good", P, "if strange or needed", "if needed"),
 ("rule: a needed word can be missing", P, "if strange or needed - words.keys() or", "if strange or"),
 ("rule: lists can have another length", P, "    if len(shapes) != len(items):\n        return None\n", "    shapes = (shapes * (len(items) + 1))[: len(items)]\n"),
 ("rule: lists that belong together are not compared", P, "_is_uneven(name, sizes):", "False:"),
 ("rule: the order in a list does not count", P, "if name in _ORDERS and not", "if False and not"),
 ("rule: pairs can be cut", P, "if name in _PARTS and (", "if False and ("),
 ("rule: a box can have no size", P, "(a - c) * (b - d) == 0 if name == \"box\" else", "False if name == \"box\" else"),
 ("rule: a matrix can have no size", P, "else a * d == b * c:", "else False:"),
 ("rule: a stream counts as a list of words", P, "_ROWS[name].is_stream == copy.is_stream(value)", "True"),
 ("rule: a colour and its function are not compared", P, "if name.startswith(\"ink\") and", "if False and"),
 ("rule: inks and inputs are not compared", P, "if name.startswith(\"inks\") and", "if False and"),
 ("rule: colours of a gradient are not counted", P, "function is not None and _outputs(copy, function) != many", "False"),
 ("rule: limits of a mesh are not counted", P, "len(copy.items(words[b\"/Decode\"])) != limits", "False"),
 ("rule: streams inside are not unpacked", P, "                streams.append(one)\n", "                pass\n"),
 ("rule: private words are not good", P, "if not _PRIVATE.fullmatch(key)}", "}"),
 ("rule: words that PDFium does not use are not good", P, " + [[one, \"any\"] for one in _NOT_DRAWN]", ""),
 *[("table: " + one, P, "    _, rows, needed = _ROWS[name]\n", "    _, rows, needed = _ROWS[name]\n    if name == \"" + one + "\" and all(copy.get(words.get(kind)) in (None, *rows[kind].encode().split(b\"|\")) for kind in needed.intersection(_KINDS) if rows[kind] != \"name\"):\n        return []\n") for one in TABLES],
 *[("list: " + one, P, "    shapes = _LISTS[name].split()\n", "    if name == \"" + one + "\":\n        return []\n    shapes = _LISTS[name].split()\n") for one in LISTS],
 # Names and lists of the page
 ("a name that no list has is good", L, "            if drawn[kind] - entries.keys():\n                raise Broken\n", ""),
 *[("name of " + one + " is not looked at", C, "    b\"" + one + "\": b\"" + kind + "\",\n", "    b\"" + one + "\": b\"/TEST\",\n") for one, kind in (("Do","/XObject"),("Tf","/Font"),("scn","/Pattern"),("SCN","/Pattern"),("gs","/ExtGState"),("cs","/ColorSpace"),("CS","/ColorSpace"),("sh","/Shading"))],
 ("default colours are not looked at", L, "(names | _IN_PLACE)", "names"),
 ("too many gaps behind a name are good", C, "        if not sign:\n            raise Broken\n", "        if not sign:\n            continue\n"),
 ("packed content that does not say so is good", C, " or _STILL_PACKED.match(data)", ""),
 ("a page without its content is good", L, "if b\"/Contents\" not in words and _DRAWN &", "if False and _DRAWN &"),
 ("parent of a page is not compared", L, "                or words.get(b\"/Parent\") != parent\n", ""),
 ("number of pages is not compared", L, "self._copy.number(self._copy.words(one)[b\"/Count\"]) != counts[one]", "False"),
 ("names of a gradient are not looked at", L, "            self._check(one, pdf_shapes.SHADING)\n", "            pass\n"),
 ("names of a colour are not looked at", L, "            self._check(one, pdf_shapes.SPACE)\n", "            pass\n"),
 ("mask of a state is not looked at", L, "            if isinstance(mask, dict):\n", "            if False:\n"),
 ("a part can be deeper than 40", L, "not isinstance(value, Ref) or depth > MAX_DEPTH", "not isinstance(value, Ref)"),
 # Fonts
 ("widths are not counted", L, "len(self._copy.items(font.get(b\"/Widths\"))) < last - first + 1", "False"),
 ("a part of a font needs no file", L, "if is_part and not has_file:", "if False:"),
 ("a name as a text needs no file", L, "is_part = name[:1] != b\"/\" or _PART", "is_part = _PART"),
 ("a font without its signs is good", L, "if has_look and b\"/Encoding\" not in font and not is_own:", "if False:"),
 ("a drawn letter can be missing", P, "        if one not in letters and is_wide:\n            return True\n", ""),
 ("a drawn font without letters is good", P, "    return not letters\n", "    return False\n"),
 ("a font that PDFium does not take is good", S, "has_file and pdfium.FPDFFont_GetIsEmbedded(font) != 1", "False"),
 # Notes
 ("a field without its kind is good", N, "    if kind is None:\n        raise Broken\n", ""),
 ("a field without its name is good", N, "    if _of_field(copy, field, b\"/T\") is None:\n        raise Broken\n", ""),
 ("a field without its font is good", N, "if _of_field(copy, field, b\"/DA\") is None and b\"/DA\" not in form:", "if False:"),
 ("a value of another kind is good", N, "if not isinstance(found, bytes) or found[:1] not in (b\"(\", b\"<\"):", "if False:"),
 ("a long value is good", N, "0 < most < _length(copy, value)", "False"),
 ("a note without its place is good", N, "if b\"/Rect\" not in note and", "if False and"),
 ("a note without lines is good", N, "or _GETS_A_LOOK.get(kind, b\"/Subtype\") not in note", ""),
 ("a typed text without a look is good", N, "(kind == b\"/FreeText\" and any", "(False and any"),
 ("a state without a look is good", N, "if state != _OFF or not (is_made or kind in _CAN_BE_EMPTY):", "if False:"),
 ("a tick without its state is good", N, "        b\"/AS\" not in note\n", "        False\n"),
 ("an invisible field is good", N, "kind == b\"/Widget\" and flags & _INVISIBLE", "False"),
 # Pictures
 ("own size of a JPEG is not compared", S, "        own, colours = _size_of_jpeg(data)\n", "        own, colours = size, _size_of_jpeg(data)[1]\n"),
 ("own size of a JPEG 2000 is not compared", S, "own = _size_of_jpx(data) if last == b\"/JPXDecode\" else size", "own = size; _ = last == b\"/JPXDecode\" and _size_of_jpx(data)"),
 ("own size of a JBIG2 is not compared", J, "sizes != [size]", "len(sizes) != 1"),
 ("number of pixels has no limit", S, "own != size or size[0] * size[1] > most", "own != size"),
 ("colours of a JPEG are not compared", S, "colours is not None and colours != _colours(copy, words)", "False"),
 ("bits of a picture are not compared", S, "bits not in (None, good) or", ""),
 ("a picture needs no colours", S, " or not (b\"/ColorSpace\" in words or is_mask or is_jpx)", ""),
 ("limits of the colours are not counted", S, "lists and {len(one) for one in lists} != {2 * _colours(copy, words)}", "False"),
 ("tiles are not counted", S, "len(parts) != tiles or ", ""),
 ("parts of a tile are not counted", S, " or any(parts[tile] != many for tile, many in said.items())", ""),
 ("rows of a fax are not counted", S, "    fax.check(data, width, height, kind, is_aligned=is_aligned)\n", "    _ = kind, is_aligned\n"),
 ("a fax can have more rows", X, "    if fax.has_more() and not fax.skip_sign():\n        raise Broken\n", ""),
 ("columns of a fax are not compared", S, "columns != width or", ""),
 ("rows in the words of a fax are not compared", S, " or rows not in (0, height)", ""),
 ("Deflate can have more rows", C, "        if seen > size + more:\n            raise Broken\n", ""),
 ("Deflate can have fewer rows", C, "if seen < enough if enough is not None else not unpacker.eof:", "if enough is None and not unpacker.eof:"),
 ("old packings can have more rows", S, "<= there <= row * rows + min(row - 1, _MORE_BYTES)", "<= there"),
 ("old packings can have fewer rows", S, "if not row * rows <= there <=", "if not there <="),
 ("a row with another size is good", S, "(width * colours * bits + 7) // 8 != row", "False"),
 ("a JBIG2 part can be missing", J, "None in found or ", ""),
 ("a picture that PDFium cannot load is good", S, "        if _is_lost(picture):\n            raise Broken\n", ""),
 ("masks are not looked at", L, "todo += [mask for mask in masks if self._copy.is_stream(mask)]", "pass"),
 ("a broken stream is good", C, "    except zlib.error as error:\n        raise Broken from error\n", "    except zlib.error:\n        return\n"),
 ("a wrong check sum is good", C, "int.from_bytes(said) not in (0, check)", "False"),
]
FAULTS = [one for one in NEW if one[0] in ONLY]
assert len(FAULTS) == 6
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
        out = subprocess.run([sys.executable, "-B", "-m", "pytest", "-p", "no:cacheprovider", "tests/test_lost_parts.py", "tests/test_load_sheet.py", "tests/test_lost_notes.py", "tests/test_fax.py", "tests/test_good_shapes.py", "tests/test_pdf_shapes.py", "tests/test_pdf_data.py", "tests/test_colours.py", "-q", "--tb=line", "-rf"],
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
    for line in pool.map(run, enumerate([("nothing planted", L, "", ""), *FAULTS[int(sys.argv[1]) :: 1]])): print(line[:600], flush=True)
