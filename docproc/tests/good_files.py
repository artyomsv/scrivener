"""Made files that are good, with each kind of part that a page can have. Their names say what is in them."""

import io
import zlib

from pypdfium2 import PdfDocument

from tests.pdfs import OWN, file, form, pdf, stream, text
from tests.test_load_sheet import (
    CHECKED,
    COMPOSED,
    DEFLATE,
    FAX,
    FAX_WORDS,
    MADE,
    PACKED,
    PIXELS,
    SIMPLE,
    as_mask,
    lzw,
    picture,
    written,
)
from tests.test_lost_parts import PATTERN, PLACES, WHOLE, jbig2_scan, page_with, part
from tests.test_page_image import SCAN, SCANS, saved, scan

JPEG = scan("DCTDecode", SCANS["DCTDecode"])
FULL = b"0 0 595 842 re f"
BLACK = form(b"0 0 300 300 re f", 6)
POWER = b"<< /FunctionType 2 /Domain [0 1] /C0 [0] /C1 [0.6] /N 1 >>"
TURNED = b"<< /FunctionType 2 /Domain [0 1] /C0 [1] /C1 [0] /N 1 >>"
ANNOT = "/Type /Annot /F 4 /Subtype"


def drawn(picture_or_form: bytes, others: dict[int, bytes] | None = None) -> bytes:
    return pdf(SCAN, "", {10: picture_or_form} | (others or {}), (10,))


def named(content: bytes, names: str, objects: dict[int, bytes]) -> bytes:
    return pdf(content, f"/Resources << {names} >>", objects)


def font(words: str, letters: bytes, others: dict[int, bytes]) -> bytes:
    return pdf(letters, "", {3: f"<< /Type /Font {words} >>".encode()} | others)


def shading(words: str, data: bytes | None = None, function: bytes = POWER) -> dict[str, bytes]:
    """The same gradient in two files. So a fault in one way to it is not hidden by the other one."""
    words += " /ColorSpace /DeviceGray /Function 22 0 R"
    one = f"<< {words} >>".encode() if data is None else stream(data, words)
    objects = {20: b"<< /Type /Pattern /PatternType 2 /Shading 21 0 R >>", 21: one, 22: function}
    return {
        "in a pattern": named(
            b"/Pattern cs /P1 scn 0 0 595 842 re f", "/Pattern << /P1 20 0 R >>", objects
        ),
        "alone": named(b"/S1 sh", "/Shading << /S1 21 0 R >>", objects),
    }


def patches(places: int) -> bytes:
    """Two pieces with curved sides. The second one begins with one side of the first one."""
    side: tuple[tuple[int, int], ...] = (
        (0, 0),
        (0, 30),
        (0, 60),
        (0, 90),
        (30, 90),
        (60, 90),
        (90, 90),
        (90, 60),
        (90, 30),
    )
    side += ((90, 0), (60, 0), (30, 0), (30, 30), (30, 60), (60, 60), (60, 30))
    first = b"".join(bytes(one) for one in side[:places]) + bytes([0, 90, 180, 240])
    later = b"".join(bytes([x, y + 90]) for x, y in side[4:places]) + bytes([40, 200])
    return b"\0" + first + b"\1" + later


def jpx(words: str) -> bytes:
    """A JPEG 2000. PDFium needs the number of bits in the PDF when a colour changes."""
    kind = "/Type /XObject /Subtype /Image /BitsPerComponent 8 /Filter /JPXDecode"
    return stream(saved(CHECKED, "JPEG2000"), f"{kind} /Width 400 /Height 400 {words}")


def _mesh() -> bytes:
    """Two triangles. A byte each for the flag, both places and the colour."""
    corners = ((0, 0, 0), (255, 0, 200), (0, 255, 90), (255, 255, 0), (255, 0, 99), (0, 255, 200))
    return b"".join(bytes([0, x, y, colour]) for x, y, colour in corners)


def _tree() -> bytes:
    """The page has its names, size and turn from two lists above it."""
    root = "/Type /Pages /Count 1 /Kids [3 0 R] /MediaBox [0 0 595 842] /Rotate 90"
    inner = "/Type /Pages /Parent 2 0 R /Count 1 /Kids [4 0 R] /CropBox [0 0 500 800]"
    helvetica = "/Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding"
    return file(
        {
            1: b"<< /Type /Catalog /Pages 2 0 R >>",
            2: f"<< {root} >>".encode(),
            3: f"<< {inner} /Resources 6 0 R >>".encode(),
            4: b"<< /Type /Page /Parent 3 0 R /Contents [5 0 R 8 0 R] >>",
            5: stream(b"q 400 0 0 400 50 50 cm /X10 Do Q"),
            6: b"<< /XObject 7 0 R /Font << /F 9 0 R >> >>",
            7: b"<< /X10 10 0 R >>",
            8: stream(text(50, 700, "TEST", size=60)),
            9: f"<< {helvetica} >>".encode(),
            10: JPEG,
        }
    )


def _notes() -> bytes:
    lines = "/InkList [[200 200 250 300 300 200]] /C [0 0 0] /BS << /W 9 >>"
    area = "/QuadPoints [50 500 150 500 50 400 150 400] /C [1 0 0]"
    notes = {
        13: f"{ANNOT} /Stamp /Rect [50 50 150 150] /AP << /N 11 0 R >>",
        14: f"{ANNOT} /Ink /Rect [200 200 300 300] {lines}",
        15: f"{ANNOT} /Highlight /Rect [50 400 150 500] {area}",
        16: f"{ANNOT} /Square /Rect [300 400 450 500] /C [0 0 0]",
    }
    objects = {at: f"<< {one} >>".encode() for at, one in notes.items()}
    return pdf(b"", f"/Annots [{' '.join(f'{at} 0 R' for at in notes)}]", objects | {11: BLACK})


def _fields() -> bytes:
    tick = "/AP << /N << /Yes 11 0 R >> >>"
    look = "/DA (/F 40 Tf 0 g)"
    objects = {
        1: "<< /Type /Catalog /Pages 2 0 R /AcroForm 30 0 R >>",
        13: f"<< {ANNOT} /Widget /Parent 31 0 R /Rect [50 50 250 150] >>",
        14: f"<< {ANNOT} /Widget /FT /Ch /T (TESTB) /V (A) /Opt [(A) (B)] /Ff 131072 {look}"
        " /Rect [50 200 250 300] >>",
        15: f"<< {ANNOT} /Widget /FT /Btn /T (TESTC) /V /Yes /AS /Yes /Rect [50 350 100 400]"
        f" {tick} >>",
        17: f"<< {ANNOT} /Widget /FT /Tx /T (TESTD) /V (1234) /Rect [300 50 400 150]"
        " /AP << /N 11 0 R >> >>",
        30: f"<< /Fields [31 0 R 14 0 R 15 0 R] {look} /DR << /Font << /F 3 0 R >> >> >>",
        31: f"<< /FT /Tx /T (TESTA) /V (1234) {look} /MaxLen 9 /Kids [13 0 R] >>",
    }
    made = {at: one.encode() for at, one in objects.items()} | {11: BLACK}
    return pdf(b"", "/Annots [13 0 R 14 0 R 15 0 R 17 0 R]", made)


def _buttons() -> bytes:
    """One button has its own look with a picture, and for the other one PDFium makes it."""
    look = (
        "/Type /XObject /Subtype /Form /BBox [0 0 1 1] /Resources << /XObject << /X1 12 0 R >> >>"
    )
    button = f"{ANNOT} /Widget /FT /Btn /Ff 65536"
    objects = {
        1: b"<< /Type /Catalog /Pages 2 0 R /AcroForm << /Fields [13 0 R 14 0 R] >> >>",
        11: stream(b"/X1 Do", look),
        12: JPEG,
        13: f"<< {button} /T (TESTA) /Rect [50 50 350 350] /AP << /N 11 0 R >> >>".encode(),
        14: f"<< {button} /T (TESTB) /Rect [50 400 350 700] /MK << /I 11 0 R /TP 1 >> >>".encode(),
    }
    return pdf(b"", "/Annots [13 0 R 14 0 R]", objects)


def _pages_of_made_files() -> dict[str, bytes]:
    found = {}
    for path in sorted(MADE.glob("*.pdf")):
        whole = PdfDocument(path)
        for at in range(len(whole)):
            one, target = PdfDocument.new(), io.BytesIO()
            one.import_pages(whole, [at])
            one.save(target)
            found[f"{path.stem}, page {at + 1}"] = target.getvalue()
    return found


_CORNERS = "/BitsPerCoordinate 8 /BitsPerComponent 8 /Decode [0 595 0 842 0 1]"
SHADINGS = {
    "colours along a line": shading("/ShadingType 2 /Coords [0 0 595 0] /Extend [true true]"),
    "colours around a point": shading(
        "/ShadingType 3 /Coords [300 400 0 300 400 200] /Domain [0 1]",
        function=b"<< /FunctionType 3 /Domain [0 1] /Functions [%s %s] /Bounds [0.5]"
        b" /Encode [0 1 1 0] >>" % (POWER, POWER),
    ),
    "colours by a function": shading(
        "/ShadingType 1 /Matrix [595 0 0 842 0 0]",
        function=stream(
            bytes([0, 99, 200, 50]),
            "/FunctionType 0 /Domain [0 1 0 1] /Range [0 1] /Size [2 2] /BitsPerSample 8",
        ),
    ),
    "colours between corners": shading(f"/ShadingType 4 /BitsPerFlag 8 {_CORNERS}", _mesh()),
    "colours in a grid": shading(
        f"/ShadingType 5 /VerticesPerRow 2 {_CORNERS}",
        bytes([0, 0, 0, 255, 0, 200, 0, 255, 90, 255, 255, 0]),
    ),
    "colours with curved sides": shading(f"/ShadingType 6 /BitsPerFlag 8 {_CORNERS}", patches(12)),
    "colours with curved insides": shading(
        f"/ShadingType 7 /BitsPerFlag 8 {_CORNERS}", patches(16)
    ),
}
_DIFFERENT = b"".join(
    bytes(PIXELS[at + x] - (PIXELS[at + x - 1] if x else 0) & 255 for x in range(400))
    for at in range(0, len(PIXELS), 400)
)
_TURNED_BYTES = bytes(range(255, -1, -1))
_SAMPLES = "/FunctionType 0 /Domain [0 1] /Range [0 1] /Size [256] /BitsPerSample 8"
_IN_PLACE = "/DefaultGray [/CalGray << /WhitePoint [0.95 1 1.08] >>]"

_ROWS_OF_PNG = b"".join(b"\2" + PIXELS[at : at + 400] for at in range(0, len(PIXELS), 400))
_WIDTHS = "/CIDToGIDMap 10 0 R /W [0 20 0 R 9 9 500]"
_NUMBERS = zlib.compress(b"".join(at.to_bytes(2, "big") for at in range(3_000)))
_CHANGED = "/Subtype /Type1 /BaseFont /Helvetica /Encoding 20 0 R"
_MAP = b"""begincmap 1 begincodespacerange <0000> <ffff> endcodespacerange
1 begincidrange <0000> <00ff> 0 endcidrange endcmap"""
_SYSTEM = "/CIDSystemInfo << /Registry (TEST) /Ordering (TEST) /Supplement 0 >>"

FILES: dict[str, bytes] = {
    **{f"picture, {place}": page_with(place, {10: JPEG}) for place in PLACES},
    **_pages_of_made_files(),
    "list above": _tree(),
    "notes": _notes(),
    "fields": _fields(),
    "buttons with a picture": _buttons(),
    "font with one byte": written(SIMPLE, PACKED),
    "font with two bytes": written(
        COMPOSED,
        PACKED,
        _WIDTHS,
        others={20: b"[500 600 700 800]", OWN: stream(_NUMBERS, DEFLATE)},
    ),
    "font with a map": written(
        COMPOSED.replace("/Identity-H", "20 0 R"),
        PACKED,
        "/CIDToGIDMap /Identity",
        others={20: stream(_MAP, f"/Type /CMap /CMapName /TEST {_SYSTEM}")},
    ),
    "changed signs": font(
        _CHANGED,
        text(50, 500, "1234", size=90),
        {20: b"<< /BaseEncoding /WinAnsiEncoding /Differences [49 /seven /eight] >>"},
    ),
    "fax": drawn(picture(FAX, f"{FAX_WORDS} /Decode [1 0]", 1)),
    "fax with colours that are turned": drawn(
        picture(FAX, FAX_WORDS.replace(">>", "/BlackIs1 true >>"), 1)
    ),
    "PNG with a table of colours": drawn(
        picture(
            zlib.compress(_ROWS_OF_PNG),
            f"{DEFLATE} /DecodeParms 21 0 R",
            8,
            "[/Indexed /DeviceRGB 255 20 0 R]",
        ),
        {
            20: stream(bytes(at // 3 for at in range(768))),
            21: b"<< /Predictor 15 /Columns 400 >>",
        },
    ),
    "LZW": drawn(picture(lzw(PIXELS), "/Filter /LZWDecode")),
    "two filters": drawn(
        picture(zlib.compress(PIXELS).hex().encode() + b">", "/Filter [/ASCIIHexDecode /Fl]")
    ),
    "one ink": drawn(
        picture(zlib.compress(PIXELS), DEFLATE, 8, "[/Separation /TEST /DeviceGray 20 0 R]"),
        {20: TURNED},
    ),
    "two inks": drawn(
        picture(
            zlib.compress(PIXELS * 2), DEFLATE, 8, "[/DeviceN [/TESTA /TESTB] /DeviceGray 20 0 R]"
        ),
        {20: stream(b"{ pop }", "/FunctionType 4 /Domain [0 1 0 1] /Range [0 1]")},
    ),
    "profile": drawn(
        picture(zlib.compress(PIXELS), DEFLATE, 8, "[/ICCBased 20 0 R]"),
        {20: stream(b"", "/N 1 /Alternate /DeviceGray")},
    ),
    "measured colours": drawn(
        picture(
            zlib.compress(PIXELS * 3),
            DEFLATE,
            8,
            "[/CalRGB << /WhitePoint [0.95 1 1.08] /Gamma [2.2 2.2 2.2]"
            " /Matrix [0.4 0.2 0 0.3 0.7 0.1 0.2 0.1 0.9] >>]",
        )
    ),
    "soft mask": as_mask(picture(zlib.compress(PIXELS), f"{DEFLATE} /Decode [1 0]"), "SMask"),
    "hard mask": as_mask(picture(FAX, FAX_WORDS, 1, "mask"), "Mask"),
    "JPEG 2000": drawn(scan("JPXDecode", SCANS["JPXDecode"])),
    "JBIG2": drawn(
        jbig2_scan(WHOLE, "/DecodeParms << /JBIG2Globals 11 0 R >>"),
        {11: stream(part(9, 62, b"TEST"))},
    ),
    **{f"{name}, {way}": one for name, both in SHADINGS.items() for way, one in both.items()},
    "fax with two lists": drawn(
        picture(
            FAX.hex().encode() + b">",
            "/Filter [/ASCIIHexDecode /CCITTFaxDecode]"
            f" /DecodeParms [null {FAX_WORDS.split('/DecodeParms ')[1]}]",
            1,
        )
    ),
    "LZW with the difference to the pixel before": drawn(
        picture(lzw(_DIFFERENT), "/Filter /LZWDecode /DecodeParms << /Predictor 2 /Columns 400 >>")
    ),
    "ink with a table": drawn(
        picture(zlib.compress(PIXELS), DEFLATE, 8, "[/Separation /TEST /DeviceGray 20 0 R]"),
        {20: stream(zlib.compress(_TURNED_BYTES), f"{DEFLATE} {_SAMPLES}")},
    ),
    "packed table of colours": drawn(
        picture(zlib.compress(PIXELS), DEFLATE, 8, "[/Indexed /DeviceGray 255 20 0 R]"),
        {20: stream(zlib.compress(_TURNED_BYTES), DEFLATE)},
    ),
    "JPEG 2000, turned": drawn(jpx("/ColorSpace /DeviceGray /Decode [1 0]")),
    "JPEG 2000 with a table of colours": drawn(
        jpx("/ColorSpace [/Indexed /DeviceGray 255 20 0 R]"), {20: stream(_TURNED_BYTES)}
    ),
    "JPEG 2000 with an ink": drawn(
        jpx("/ColorSpace [/Separation /TEST /DeviceGray 20 0 R]"), {20: TURNED}
    ),
    "JPEG 2000 as a soft mask": as_mask(jpx("/ColorSpace /DeviceGray /Decode [1 0]"), "SMask"),
    "drawn letters with usual names": font(
        "/Subtype /Type3 /FontBBox [0 0 1000 1000] /FontMatrix [0.001 0 0 0.001 0 0] /FirstChar 49"
        " /LastChar 55 /Widths [1000 0 0 0 0 0 1000] /CharProcs << /one 20 0 R /seven 21 0 R >>"
        " /Encoding << /BaseEncoding /WinAnsiEncoding /Differences [49 /one 55 /seven] >>",
        text(50, 500, "17", size=90),
        {20: stream(b"1000 0 d0 0 0 300 900 re f"), 21: stream(b"1000 0 d0 0 0 900 300 re f")},
    ),
    "other colours for the page": named(
        SCAN,
        f"/ColorSpace << {_IN_PLACE} >> /XObject << /X10 10 0 R >>",
        {10: picture(zlib.compress(PIXELS), DEFLATE)},
    ),
    "state": named(
        b"/G1 gs " + FULL,
        "/ExtGState << /G1 << /Type /ExtGState /ca 0.6 /BM /Multiply /LW 2 /D [[30 10] 0] >> >>",
        {},
    ),
    "colour of the page": named(
        b"/TESTC cs 1 scn " + FULL,
        "/ColorSpace << /TESTC [/Separation /TEST /DeviceGray 20 0 R] >>",
        {20: TURNED},
    ),
    "small tiles": named(
        b"/Pattern cs /P1 scn " + FULL,
        "/Pattern << /P1 13 0 R >>",
        {
            13: stream(
                b"0 0 20 20 re f",
                PATTERN.split("/BBox")[0] + "/BBox [0 0 30 30] /XStep 40 /YStep 40",
            )
        },
    ),
}
