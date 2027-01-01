"""The good shapes of what a page is made of (part 05, section 6.3).

PDFium says nothing when an entry is missing, leads nowhere or has a wrong kind. So the tables name
each entry that we know and the kinds of value that are good. Whatever else a page has is not sure.

A row is "Name=shape", or "Name!=shape" when the entry must be there. A shape is a word of _PLAIN, a
table, a list, or the value itself, and "|" stands between two good ones. "any": nobody looks at it.
"""

import re
from itertools import chain, repeat
from typing import NamedTuple

from docproc.pdf_copy import Broken, PdfCopy, Ref, Value, signs


def _words(text: str) -> list[str]:
    return text.split()


_NUMBER = rb"[-+]?(?:\d+\.?\d*|\.\d+)"
_PLAIN = {
    "number": re.compile(_NUMBER),
    "here": re.compile(_NUMBER),  # PDFium does not follow a reference to it
    "not0": re.compile(rb"(?=.*[1-9])" + _NUMBER),
    "whole": re.compile(rb"[-+]?\d+"),
    "text": re.compile(rb"[(<].*", re.DOTALL),
    "name": re.compile(rb"/.+", re.DOTALL),
}
_BOOL = "true|false"
_FUNCTION = "sampled|power|joined|program"
_LETTERS = "/WinAnsiEncoding|/MacRomanEncoding|/MacExpertEncoding|/StandardEncoding|letters"
# An ink, and a colour of the page in place of a usual one, cannot be made of inks or a table.
PLAIN_SPACE = "/DeviceGray|/DeviceRGB|/DeviceCMYK|icc|calgray|calrgb|lab|gray1|rgb1|cmyk1"
# A table of colours is not made of another table, and no space is made of a pattern.
_BASE = f"{PLAIN_SPACE}|ink|inks|inks5"
SPACE = f"{_BASE}|/Pattern|indexed|pattern1|pattern2"
SHADING = "across|between|round|mesh|grid"
_FILTER = (
    "/FlateDecode|/Fl|/LZWDecode|/LZW|/ASCII85Decode|/A85|/ASCIIHexDecode|/AHx|/RunLengthDecode|/RL"
    "|/CCITTFaxDecode|/CCF|/DCTDecode|/DCT|/JPXDecode|/JBIG2Decode"
)
_MODE = "/" + "|/".join(
    _words(
        "Normal Compatible Multiply Screen Overlay Darken Lighten ColorDodge ColorBurn HardLight"
        " SoftLight Difference Exclusion Hue Saturation Color Luminosity"
    )
)
# The maps of letters that each reader has (ISO 32000, table 116).
_MAP = "/H|/V|/83pv-RKSJ-H|/90pv-RKSJ-H|/KSCpc-EUC-H|" + "|".join(
    f"/{name}-{way}"
    for name in _words(
        "Identity GB-EUC GBpc-EUC GBK-EUC GBKp-EUC GBK2K UniGB-UCS2 UniGB-UTF16 B5pc HKscs-B5 ETen-B5"
        " ETenms-B5 CNS-EUC UniCNS-UCS2 UniCNS-UTF16 90ms-RKSJ 90msp-RKSJ Add-RKSJ"
        " EUC Ext-RKSJ UniJIS-UCS2 UniJIS-UCS2-HW UniJIS-UTF16 KSC-EUC KSCms-UHC KSCms-UHC-HW"
        " UniKS-UCS2 UniKS-UTF16"
    )
    for way in "HV"
)

# Each shape in its place. A "*" stands for as many of the same as there are.
_LISTS = {
    "numbers": "number *",
    "none": "",
    "one": "number",
    "two": "number number",
    "three": "number number number",
    "four": "number number number number",
    "six": "number number number number number number",
    "nine": "number number number number number number number number number",
    "box": "number number number number",
    "matrix": "number number number number number number",
    "names": "name *",
    "pens": "pairs *",
    "pairs": "number *",
    "areas": "number *",
    "threes": "number *",
    "ends": f"{_BOOL} {_BOOL}",
    "border": "number number number",
    "border4": "number number number numbers",
    "dash": "numbers number",
    "filters": f"{_FILTER} *",
    "packings": "packing|null *",
    "contents": "content *",
    "functions": f"{_FUNCTION} *",
    "transfers": f"{_FUNCTION} {_FUNCTION} {_FUNCTION} {_FUNCTION}",
    "modes": f"{_MODE} *",
    "changes": "whole|name|/ *",
    "widths": "number|numbers *",
    "heights": "number|threes *",
    "options": "text|option *",
    "option": "text text",
    "inner": "inside",
    "icc": "/ICCBased profile",
    "indexed": f"/Indexed {_BASE} whole text|data",
    "ink": f"/Separation name {PLAIN_SPACE} {_FUNCTION}",
    "inks": f"/DeviceN names {PLAIN_SPACE} {_FUNCTION}",
    "inks5": f"/DeviceN names {PLAIN_SPACE} {_FUNCTION} any",
    "calgray": "/CalGray greys",
    "calrgb": "/CalRGB mixed",
    "lab": "/Lab measured",
    "gray1": "/DeviceGray",
    "rgb1": "/DeviceRGB",
    "cmyk1": "/DeviceCMYK",
    "pattern1": "/Pattern",
    "pattern2": f"/Pattern {_BASE}|indexed",
}

# PDFium does not draw with these: words for other programs and for people, for print, and sizes that
# it finds itself. "OC" is a layer: part 05 names it.
_NOT_DRAWN = _words(
    "Metadata PieceInfo StructParent StructParents LastModified ID AF Lang Measure PtData OC Name OPI"
    " Length1 Length2 Length3 ProcSet ProcSets Properties Intent RI"
    # Words of single programs without a sign in them.
    " ITXT WinCharSet BBType Private OutputBin OneVisionPageColorsInfo TrnCustomData HideInf Page"
    " Bezier Embed ResName Src LMTXRegistry"
)
# A note has far more of them: who wrote it, what a click does, and lists that lost_notes looks at.
_OF_NOTE = _words(
    "A AA Parent P Popup TU TM NM M Contents RC Subj CreationDate IRT RT IT H Dest PA Open State"
    " StateModel Sy FS Sound Movie Mix DS DV Kids Lock SV DR BE RD CL LE L"
    " Vertices LL LLE LLO Cap CO CP Rotate FixedPrint RichMediaContent RichMediaSettings"
    " OverlayText Repeat RO ExData 3DD 3DV 3DA 3DI 3DB FontName Rotation"
)
_FIELD = (
    "FT=/Tx|/Ch|/Btn|/Sig T=text V=text|name|/|list|dict|stream|number|true|false DA=text Ff=whole"
    " MaxLen=number Q=0|1|2 Opt=options TI=whole I=numbers"
)
# Private words of a program have such a sign: /PTEX.FileName, /pdftk_PageNum. No word of PDF has one.
_PRIVATE = re.compile(rb"/[^._:]*[._:].*", re.DOTALL)
_OF_STREAM = f"Length!=whole Filter={_FILTER}|filters DecodeParms=packing|packings|null DL=whole"

_CORNER = "BitsPerCoordinate!=1|2|4|8|12|16|24|32 BitsPerComponent!=1|2|4|8|12|16"

# "stream" in front: it has content.
_TABLES = {
    "pages": "Type=/Pages Kids!=list Count!=whole Parent=dict Resources=lists MediaBox=box"
    " CropBox=box Rotate=whole",
    "page": "Type=/Page Parent!=dict Contents=content|contents Resources=lists MediaBox!=box"
    " CropBox=box Rotate=0|90|180|270|360|-90|-180|-270 Annots=list Group=group BleedBox=any"
    " TrimBox=any ArtBox=any Thumb=any Tabs=any AA=any B=any Dur=any Trans=any PZ=any UserUnit=number"
    " SeparationInfo=any TemplateInstantiated=any PresSteps=any VP=any BoxColorInfo=any",
    "lists": "Font=dict XObject=dict Pattern=dict ExtGState=dict ColorSpace=dict Shading=dict"
    " Encoding=any Subtype=any",
    "content": "stream BBox=any Matrix=any Resources=any Group=any FormType=any Type=any"
    " Subtype=any LC=any",
    "data": "stream Type=name Subtype=name",
    "packing": "Predictor=1|2|10|11|12|13|14|15 Colors=whole BitsPerComponent=whole Columns=whole EarlyChange=0|1"
    f" K=whole Rows=whole EndOfLine={_BOOL} EncodedByteAlign={_BOOL} EndOfBlock={_BOOL}"
    f" BlackIs1={_BOOL} DamagedRowsBeforeError=whole Quality=any JBIG2Globals=data ColorTransform=0|1",
    # What a page draws.
    "form": "stream Type=/XObject Subtype=/Form FormType=1 BBox!=box Matrix=matrix Resources=lists"
    " Group=group Ref=any",
    "group": f"Type=/Group S!=/Transparency CS={SPACE} I={_BOOL} K={_BOOL}",
    "picture": f"stream Type=/XObject Subtype!=/Image Width!=whole Height!=whole ColorSpace={SPACE}"
    f" BitsPerComponent=1|2|4|8|16 ImageMask={_BOOL} Decode=numbers Mask=stream|numbers SMask=stream|/None"
    f" SMaskInData=0|1 Interpolate={_BOOL} Matte=numbers Alternates=any ColorTransform=any"
    " BBox=any",
    "tile": "stream Type=/Pattern PatternType!=1 PaintType!=1|2 TilingType=1|2|3 BBox!=box"
    " XStep!=not0 YStep!=not0 Matrix=matrix Resources=lists",
    "run": f"Type=/Pattern PatternType!=2 Shading!={SHADING} Matrix=matrix ExtGState=state",
    "letter": "stream",
    "state": "Type=/ExtGState LW=number LC=0|1|2 LJ=0|1|2 ML=number D=dash"
    f" CA=number ca=number AIS={_BOOL} TK={_BOOL} BM={_MODE}|modes SMask=/None|cover"
    f" TR=/Identity|{_FUNCTION}|transfers TR2=/Identity|/Default|{_FUNCTION}|transfers OP={_BOOL} op={_BOOL} OPM=0|1"
    " BG=any BG2=any UCR=any UCR2=any HT=any FL=any SM=any SA=any",
    "cover": f"Type=/Mask S!=/Luminosity|/Alpha G!=stream BC=numbers TR=/Identity|{_FUNCTION}",
    # Fonts.
    "simple": "Type=/Font Subtype!=/Type1|/MMType1|/TrueType BaseFont!=name|text FirstChar=whole"
    f" LastChar=whole Widths=numbers Encoding={_LETTERS} FontDescriptor=look ToUnicode=unicode|/Identity-H|/Identity-V",
    "drawn": "Type=/Font Subtype!=/Type3 FontBBox!=four FontMatrix!=matrix FirstChar!=whole"
    " LastChar!=whole Widths!=numbers Encoding!=letters CharProcs!=dict Resources=lists"
    " FontDescriptor=look BaseFont=name CIDToGIDMap=any ToUnicode=any",  # its letters are drawings
    "composed": f"Type=/Font Subtype!=/Type0 BaseFont!=name|text Encoding!={_MAP}|map"
    " DescendantFonts!=inner ToUnicode=unicode|/Identity-H|/Identity-V",
    "inside": "Type=/Font Subtype!=/CIDFontType0|/CIDFontType2 BaseFont!=name|text CIDSystemInfo!=system"
    " FontDescriptor!=look DW=number W=widths DW2=two W2=heights CIDToGIDMap=/Identity|data"
    " FontInfo=any",
    "look": "Type=/FontDescriptor FontName=any Flags!=whole FontBBox=four ItalicAngle=number"
    " Ascent=number Descent=number CapHeight=number XHeight=number StemV=number StemH=number"
    " AvgWidth=number MaxWidth=number MissingWidth=number Leading=number FontFile=data FontFile2=data"
    " FontFile3=data FontFamily=any FontStretch=any FontWeight=any CharSet=any CIDSet=any Style=any"
    " FD=any Subtype=any SubType=any BaseFont=any FontMatrix=any AverageWidth=any MxWidth=any",
    "letters": "Type=/Encoding BaseEncoding=/WinAnsiEncoding|/MacRomanEncoding|/MacExpertEncoding"
    "|/StandardEncoding Differences=changes",
    "map": "stream Type=/CMap CMapName=name CIDSystemInfo=system WMode=0|1",
    "unicode": "stream Type=/CMap CMapName=name CIDSystemInfo=system WMode=0|1 UseCMap=any",
    "system": "Registry!=text Ordering!=text Supplement!=whole",
    # Colours.
    "profile": f"stream N!=1|3|4 Alternate={SPACE} Range=pairs",
    "greys": "WhitePoint!=three BlackPoint=three Gamma=number",
    "mixed": "WhitePoint!=three BlackPoint=three Gamma=three Matrix=nine",
    "measured": "WhitePoint!=three BlackPoint=three Range=four",
    "sampled": "stream Type=/Function FunctionType!=0 Domain!=pairs Range!=pairs Size!=numbers"
    " BitsPerSample!=1|2|4|8|12|16|24|32 Order=1|3 Encode=numbers Decode=numbers",
    "power": "Type=/Function FunctionType!=2 Domain!=two N!=here C0!=numbers C1!=numbers Range=pairs",
    "joined": "Type=/Function FunctionType!=3 Domain!=two Functions!=functions Bounds!=numbers Encode!=numbers"
    " Range=pairs",
    "program": "stream Type=/Function FunctionType!=4 Domain!=pairs Range!=pairs",
    "across": f"Type=/Shading ShadingType!=1 ColorSpace!={SPACE} Function!={_FUNCTION}|functions Domain=four"
    f" Matrix=matrix BBox=box Background=numbers AntiAlias={_BOOL}",
    "between": f"Type=/Shading ShadingType!=2 ColorSpace!={SPACE} Coords!=four Function!={_FUNCTION}|functions"
    f" Domain=two Extend=ends BBox=box Background=numbers AntiAlias={_BOOL}",
    "round": f"Type=/Shading ShadingType!=3 ColorSpace!={SPACE} Coords!=six Function!={_FUNCTION}|functions"
    f" Domain=two Extend=ends BBox=box Background=numbers AntiAlias={_BOOL}",
    "mesh": f"stream Type=/Shading ShadingType!=4|6|7 BitsPerFlag!=2|4|8 ColorSpace!={SPACE}"
    f" {_CORNER} Decode!=pairs"
    f" Function={_FUNCTION}|functions BBox=box Background=numbers AntiAlias={_BOOL}",
    "grid": f"stream Type=/Shading ShadingType!=5 VerticesPerRow!=whole ColorSpace!={SPACE}"
    f" {_CORNER} Decode!=pairs"
    f" Function={_FUNCTION}|functions BBox=box Background=numbers AntiAlias={_BOOL}",
    "note": "Type=/Annot Subtype!=name Rect=four F=whole AS=name CA=number C=none|one|three|four"
    " IC=none|one|three|four"
    f" ca=number BM={_MODE} BS=line Border=border|border4 InkList=pens"
    f" QuadPoints=areas AP=dict MK=marks {_FIELD} " + " ".join(f"{one}=any" for one in _OF_NOTE),
    # A list above a field. It can hold the words of the field.
    "field": f"{_FIELD} " + " ".join(f"{one}=any" for one in _OF_NOTE),
    # What PDFium makes the look of a field with.
    "marks": "R=0|90|180|270|360 BC=none|one|three|four BG=none|one|three|four CA=text"
    " RC=text AC=text I=stream RI=stream IX=stream IF=fit TP=whole",
    "fit": f"SW=name S=name A=two FB={_BOOL}",
    "line": "Type=/Border Subtype=any W=number S=name D=numbers",
}


class _Table(NamedTuple):
    is_stream: bool
    rows: dict[bytes, str]
    needed: frozenset[bytes]


def _table(text: str) -> _Table:
    words = text.split()
    is_stream = words[0] == "stream"
    words = words[is_stream:] + (_OF_STREAM.split() if is_stream else [])
    rows = [one.split("=") for one in words] + [[one, "any"] for one in _NOT_DRAWN]
    return _Table(
        is_stream,
        {b"/" + name.removesuffix("!").encode(): shape for name, shape in rows},
        frozenset(b"/" + name[:-1].encode() for name, _ in rows if name.endswith("!")),
    )


_ROWS = {name: _table(text) for name, text in _TABLES.items()}
# These say which table counts. So the others are not for this value.
_KINDS = (b"/Subtype", b"/PatternType", b"/ShadingType", b"/FunctionType")
_ORDERS = {
    "widths": re.compile("(nl|nnn)*"),
    "heights": re.compile("(nl|nnnnn)*"),
    "changes": re.compile("(na+)*"),
}
# Two limits, or the two numbers of a place. An area has four places. A letter in a line from top to
# bottom has its height and its place. A pen has a line.
_PARTS = {"pairs": 2, "areas": 8, "threes": 3, "pens": 1}
# A function can join others, and these again others.
_MAX_JOINED = 9
# Bytes of a table of colours. Some programs write more than they need.
_MAX_TABLE = 65_536
# PDFium takes no more functions for one gradient.
_MAX_FUNCTIONS = 4
# The caller unpacks these itself: it needs what is inside.
_OF_CALLER = frozenset(["form", "tile", "letter", "picture", "unicode"])
_COLOURS = {
    b"/DeviceGray": 1,
    b"/CalGray": 1,
    b"/Indexed": 1,
    b"/Separation": 1,
    b"/DeviceRGB": 3,
    b"/CalRGB": 3,
    b"/Lab": 3,
    b"/DeviceCMYK": 4,
}


def colours(copy: PdfCopy, space: Value) -> int:
    """How many numbers a colour of this kind has."""
    parts = copy.items(space) or [None]
    kind = copy.get(parts[0])
    if kind == b"/ICCBased" and len(parts) > 1:
        return copy.number(copy.words(parts[1]).get(b"/N"))
    if kind == b"/DeviceN" and len(parts) > 1:
        return len(copy.items(parts[1]))
    if not isinstance(kind, bytes) or kind not in _COLOURS:
        raise Broken
    return _COLOURS[kind]


def _inputs(copy: PdfCopy, function: Value) -> int:
    return len(copy.items(copy.words(function).get(b"/Domain")))


def _outputs(copy: PdfCopy, function: Value) -> int:
    """How many numbers a function gives."""
    for _ in range(_MAX_JOINED):
        words = copy.words(function)
        if b"/Functions" not in words:
            break
        function = (copy.items(words[b"/Functions"]) or [None])[0]
    size = len(copy.items(words.get(b"/C0") or words.get(b"/Range")))
    return size if b"/C0" in words else size // 2


def _sizes(copy: PdfCopy, function: Value) -> tuple[int, int]:
    """The limits that it has for what it takes, and how many numbers it gives."""
    return _inputs(copy, function), _outputs(copy, function)


def check(copy: PdfCopy, value: Value, shape: str) -> list[Ref]:
    """Broken: the value, or something that it leads to, has no good shape.

    The answer has the streams inside of it that the caller must still unpack.
    """
    todo, streams = [(value, shape)], []
    while todo:
        one, name = todo.pop()
        if isinstance(one, Ref):
            if (one, name) in copy.good:
                continue
            copy.good.add((one, name))
            if copy.is_stream(one) and not name.startswith("stream") and name not in _OF_CALLER:
                streams.append(one)
        todo += _inside(copy, one, name)
    return streams


def _inside(copy: PdfCopy, value: Value, shape: str) -> list[tuple[Value, str]]:
    """What the value consists of, each part with its own shape."""
    if shape == "any":
        return []
    found = copy.get(value)
    for name in shape.split("|"):
        if isinstance(found, bytes):
            # PDFium does not follow each reference to a name, or to a "true" in a list. So they stand
            # in their place.
            is_odd = isinstance(value, Ref) and (found[:1] in (b"/", b"t", b"f") or name == "here")
            good = _PLAIN[name].fullmatch(found) if name in _PLAIN else name.encode() == found
            if good and not is_odd:
                return []
        elif isinstance(found, list) and (name == "list" or name in _LISTS):
            inner = _in_list(copy, found, name)
            if inner is not None:
                return inner
        elif isinstance(found, dict):
            if name == ("stream" if copy.is_stream(value) else "dict"):
                return []
            if name in _ROWS and _ROWS[name].is_stream == copy.is_stream(value):
                inner = _in_table(copy, found, name)
                if inner is not None:
                    return inner
    raise Broken


def _in_list(copy: PdfCopy, items: list[Value], name: str) -> list[tuple[Value, str]] | None:
    """None: it is a list of another shape."""
    if name == "list":
        return []
    shapes = _LISTS[name].split()
    if shapes[-1:] == ["*"]:
        shapes = list(chain(repeat(shapes[0], len(items))))
    if len(shapes) != len(items):
        return None
    first = shapes[0] if shapes and "|" not in shapes[0] else ""
    if first[:1] == "/" and copy.get(items[0]) != first.encode():
        return None
    order = "".join(_letter(copy.get(one)) for one in items) if name in _ORDERS else ""
    if name in _ORDERS and not _ORDERS[name].fullmatch(order):
        raise Broken
    if name in ("box", "matrix"):
        a, b, c, d = (copy.decimal(one) for one in items[:4])
        # PDFium draws nothing in a place without a size.
        if (a - c) * (b - d) == 0 if name == "box" else a * d == b * c:
            raise Broken
    if name in _PARTS and (not items or len(items) % _PARTS[name]):
        raise Broken
    if name.startswith("ink"):
        inks = 1 if name == "ink" else len(copy.items(items[1]))
        if (2 * inks, colours(copy, items[2])) != _sizes(copy, items[3]):
            raise Broken
    if name == "indexed":
        table = items[3]
        has_all = (copy.number(items[2]) + 1) * colours(copy, items[1])
        is_stream = copy.is_stream(table)
        there = copy.unpacked(table, _MAX_TABLE) if is_stream else signs(copy.get(table))
        if len(there) < has_all:
            raise Broken
    return list(zip(items, shapes, strict=True))


def _letter(value: Value) -> str:
    """Stands for a list, a name or a number in _ORDERS."""
    if isinstance(value, bytes):
        return "a" if value[:1] == b"/" else "n"
    return "l"


def _check_gradient(copy: PdfCopy, words: dict[bytes, Value]) -> None:
    """Its colours, its function and its limits belong together."""
    many = colours(copy, words[b"/ColorSpace"])
    function = words.get(b"/Function")
    if function is not None:
        # One for all colours, or one for each. Only the first kind has two places as its input.
        takes = 4 if copy.get(words[b"/ShadingType"]) == b"1" else 2
        found = [_sizes(copy, one) for one in copy.items(function)]
        is_split = {*found} == {(takes, 1)} and len(found) == many <= _MAX_FUNCTIONS
        if found != [(takes, many)] and not is_split:
            raise Broken
        if copy.get(copy.items(words[b"/ColorSpace"])[0]) == b"/Indexed":
            raise Broken
    if len(copy.items(words.get(b"/Background"))) != (many if b"/Background" in words else 0):
        raise Broken
    # Two places and each colour have their limits.
    limits = 6 if function is not None else 4 + 2 * many
    if b"/Decode" in words and len(copy.items(words[b"/Decode"])) != limits:
        raise Broken


def _in_table(
    copy: PdfCopy, words: dict[bytes, Value], name: str
) -> list[tuple[Value, str]] | None:
    """None: it is a dictionary of another kind."""
    _, rows, needed = _ROWS[name]
    for kind in needed.intersection(_KINDS, words):
        said = copy.get(words[kind])
        if rows[kind] != "name" and said not in rows[kind].encode().split(b"|"):
            return None
    sizes = {key: len(copy.items(words[key])) for key in _SAME_SIZE.get(name, ()) if key in words}
    if b"/ColorSpace" in words and b"/ShadingType" in words:
        _check_gradient(copy, words)
    if name in _CHECKS:
        _CHECKS[name](copy, words)
    if name == "drawn" and _lacks_a_letter(copy, words):
        raise Broken
    if name == "joined":
        every = {_sizes(copy, one) for one in copy.items(words.get(b"/Functions"))}
        if [takes for takes, _ in every] != [2]:
            raise Broken
    if b"/DecodeParms" in words:
        _check_packings(copy, words)
    strange = {key for key in words.keys() - rows.keys() if not _PRIVATE.fullmatch(key)}
    if strange or needed - words.keys() or _is_uneven(name, sizes):
        raise Broken
    return [(one, rows.get(key, "any")) for key, one in words.items()]


def _check_matte(copy: PdfCopy, words: dict[bytes, Value]) -> None:
    """The colour that is mixed into the picture already. PDFium leaves out one of another length."""
    mask = words.get(b"/SMask")
    matte = copy.words(mask).get(b"/Matte") if copy.is_stream(mask) else None
    if matte is not None and len(copy.items(matte)) != colours(copy, words.get(b"/ColorSpace")):
        raise Broken


def _check_transfer(copy: PdfCopy, words: dict[bytes, Value]) -> None:
    """A function that changes each colour alone takes one number and gives one."""
    every = [one for name in (b"/TR", b"/TR2") for one in copy.items(words.get(name))]
    if any(_sizes(copy, one) != (2, 1) for one in every if isinstance(copy.get(one), dict)):
        raise Broken


def _check_cover(copy: PdfCopy, words: dict[bytes, Value]) -> None:
    """The colour behind a mask is one of its group. PDFium takes black for a colour of another kind."""
    _check_transfer(copy, words)
    if b"/BC" in words:
        group = copy.words(copy.words(words.get(b"/G")).get(b"/Group"))
        space = group.get(b"/CS")
        kind = copy.get((copy.items(space) or [None])[0])
        if kind not in _BEHIND or len(copy.items(words[b"/BC"])) != colours(copy, space):
            raise Broken


_BEHIND = (b"/DeviceGray", b"/DeviceRGB", b"/DeviceCMYK", b"/CalGray", b"/CalRGB", b"/ICCBased")
_CHECKS = {"picture": _check_matte, "state": _check_transfer, "cover": _check_cover}


# Lists that belong together: one is cut when they do not have the same size.
_SAME_SIZE = {
    "power": (b"/C0", b"/C1", b"/Range"),
    "sampled": (b"/Domain", b"/Size", b"/Encode", b"/Range", b"/Decode"),
    "joined": (b"/Functions", b"/Bounds", b"/Encode"),
}


def _is_uneven(name: str, sizes: dict[bytes, int]) -> bool:
    if name == "power":
        outputs = sizes[b"/C0"]
        return sizes[b"/C1"] != outputs or sizes.get(b"/Range", 2 * outputs) != 2 * outputs
    if name == "sampled":
        inputs = sizes[b"/Size"] * 2
        outputs = sizes[b"/Range"]
        return (
            sizes[b"/Domain"] != inputs
            or sizes.get(b"/Encode", inputs) != inputs
            or sizes.get(b"/Decode", outputs) != outputs
        )
    if name == "joined":
        many = sizes[b"/Functions"]
        return not many or sizes[b"/Bounds"] != many - 1 or sizes[b"/Encode"] != 2 * many
    return False


def _check_packings(copy: PdfCopy, words: dict[bytes, Value]) -> None:
    """PDFium leaves out the words for the packing when only one of the two is a list."""
    filters, packings = copy.get(words.get(b"/Filter")), copy.get(words[b"/DecodeParms"])
    if not any(copy.packings(words)):
        return
    if isinstance(filters, list) and isinstance(packings, list):
        is_even = len(filters) == len(packings)
    else:
        is_even = isinstance(filters, bytes) and isinstance(packings, dict)
    if not is_even:
        raise Broken


def _lacks_a_letter(copy: PdfCopy, font: dict[bytes, Value]) -> bool:
    """Each sign with a width has a name in the font itself, and a drawing with this name.

    Some programs also name signs that the font does not have. They give them no width.
    """
    signs_of, letters = copy.words(font.get(b"/Encoding")), copy.words(font.get(b"/CharProcs"))
    at, drawn = 0, set()
    for one in copy.items(signs_of.get(b"/Differences")):
        if not isinstance(one, bytes) or one[:1] != b"/":
            at = copy.number(one)
            continue
        # The last name counts.
        drawn.discard(at)
        if one in letters:
            drawn.add(at)
        at += 1
    first = copy.number(font.get(b"/FirstChar"))
    widths = enumerate(copy.items(font.get(b"/Widths")), first)
    return not letters or any(copy.decimal(one) != 0 and at not in drawn for at, one in widths)
