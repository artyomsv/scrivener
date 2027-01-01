"""Good files with the words that no file of good_files has. Together they have each word of each table.

Each word does something that a person can see where PDFium lets it, so a lost one changes the picture.
"""

import zlib

from PIL import Image

from tests.good_files import ANNOT, FILES, FULL, POWER, drawn, font, named
from tests.pdfs import pdf, stream, text
from tests.test_fax import packed
from tests.test_load_sheet import (
    CHECKED,
    COMPOSED,
    DEFLATE,
    FAX_WORDS,
    PACKED,
    PIXELS,
    SIMPLE,
    lzw,
    picture,
    written,
)
from tests.test_page_image import SCAN, saved

WHITE = "/WhitePoint [0.95 1 1.08]"
HELVETICA = "/Font << /F << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> >>"
NUMBER = b"0 g " + text(50, 500, "1234", size=90)
SMALL = text(50, 300, "5678", size=90)
TURN = stream(b"{ 1 exch sub }", "/FunctionType 4 /Domain [0 1] /Range [0 1]")
LOOK = "/DA (/F 40 Tf 0 g)"


def paper(colour: bytes, space: str, objects: dict[int, bytes] | None = None) -> bytes:
    """The paper has this colour, and a number stands on it."""
    names = f"/ColorSpace << /TESTC {space} >> {HELVETICA}"
    return named(b"/TESTC cs " + colour + b" scn " + FULL + b" " + NUMBER, names, objects or {})


def in_state(words: str, content: bytes, objects: dict[int, bytes] | None = None) -> bytes:
    names = f"/ExtGState << /G1 << /Type /ExtGState {words} >> >> {HELVETICA}"
    return named(b"/G1 gs " + content, names, objects or {})


def covered(space: str, words: str) -> bytes:
    """The mask has the upper half of the page, and the rest has the colour behind it."""
    group = f"/Group << /S /Transparency /CS {space} /I true /K false >>"
    mask = f"/SMask << /Type /Mask /S /Luminosity /G 20 0 R {words} >>"
    half = stream(b"1 g 0 450 595 400 re f", f"/Subtype /Form /BBox [0 0 595 842] {group}")
    return in_state(mask, NUMBER + SMALL, {20: half, 21: TURN})


def gradient(words: str, function: str = "22 0 R", data: bytes | None = None) -> bytes:
    """It has a colour of its own around it, and the page shows only a part of it."""
    words += " /ColorSpace /DeviceGray /Background [0.4] /BBox [50 50 500 700] /AntiAlias false"
    words += f" /Function {function}"
    part = f"<< {words} >>".encode() if data is None else stream(data, words)
    pattern = b"<< /PatternType 2 /Shading 21 0 R /Matrix [1 0 0 1 20 20] /ExtGState << /ca 1 >> >>"
    objects = {20: pattern, 21: part, 22: POWER}
    return named(b"/Pattern cs /P1 scn " + FULL, "/Pattern << /P1 20 0 R >>", objects)


def fields(*every: str, form_words: str = LOOK, font: str = "Helvetica") -> bytes:
    """Fields without a look. PDFium makes it, with the font and the words of the form."""
    objects = {
        1: b"<< /Type /Catalog /Pages 2 0 R /AcroForm 30 0 R >>",
        3: f"<< /Type /Font /Subtype /Type1 /BaseFont /{font} >>".encode(),
    }
    names = " ".join(f"{at} 0 R" for at in range(40, 40 + len(every)))
    fonts = "/DR << /Font << /F 3 0 R >> >>"
    objects[30] = f"<< /Fields [{names}] {form_words} {fonts} >>".encode()
    for at, words in enumerate(every, 40):
        place = f"/Rect [50 {50 + (at - 40) * 190} 350 {220 + (at - 40) * 190}]"
        objects[at] = f"<< {ANNOT} /Widget /T (TEST{at}) {place} {words} >>".encode()
    objects[11] = stream(b"0 0 9 5 re f", "/Type /XObject /Subtype /Form /BBox [0 0 9 9]")
    return pdf(b"", f"/Annots [{names}]", objects)


def _field_with_all_from_above() -> bytes:
    above = (
        f"/FT /Ch /T (TESTA) /Opt [(1111) (2222) (3333)] /TI 1 /I [1] /V (2222) /Q 1 /Ff 0 {LOOK}"
    )
    objects = {
        1: b"<< /Type /Catalog /Pages 2 0 R /AcroForm 30 0 R >>",
        13: f"<< {ANNOT} /Widget /Parent 31 0 R /Rect [50 50 350 250] >>".encode(),
        30: b"<< /Fields [31 0 R] /DR << /Font << /F 3 0 R >> >> >>",
        31: f"<< {above} /Kids [13 0 R] >>".encode(),
    }
    return pdf(b"", "/Annots [13 0 R]", objects)


def _notes() -> bytes:
    lines = "/C [1 0 0] /IC [0 0.5 0.5] /CA 0.5 /ca 0.5 /BM /Multiply"
    notes = {
        13: f"{ANNOT} /Square /Rect [50 50 250 250] {lines} /Border [0 0 9 [20 10]]",
        14: f"{ANNOT} /Circle /Rect [50 300 250 500] {lines} /BS << /W 9 /S /D /D [20 10] >>",
        15: f"{ANNOT} /Stamp /Rect [300 50 500 250] /AS /On /AP << /N << /On 11 0 R >> >>",
    }
    objects = {at: f"<< {one} >>".encode() for at, one in notes.items()}
    box = stream(b"0 0 9 5 re f", "/Type /XObject /Subtype /Form /BBox [0 0 9 9]")
    return pdf(b"", f"/Annots [{' '.join(f'{at} 0 R' for at in notes)}]", objects | {11: box})


def _matte() -> bytes:
    """Black is mixed into the colours already, as much as the mask hides."""
    mask = bytes(255 - one // 2 for one in PIXELS)
    mixed = bytes(200 * one // 255 for one in mask for _ in range(3))
    words = f"{DEFLATE} /SMask 11 0 R"
    see_through = picture(zlib.compress(mask), f"{DEFLATE} /Matte [0 0 0]")
    return drawn(picture(zlib.compress(mixed), words, 8, "/DeviceRGB"), {11: see_through})


def _see_through_jpeg_2000() -> bytes:
    whole = Image.merge("RGBA", [Image.new("L", CHECKED.size)] * 3 + [CHECKED])
    words = "/BitsPerComponent 8 /Filter /JPXDecode /SMaskInData 1 /ColorSpace /DeviceRGB"
    kind = f"/Type /XObject /Subtype /Image /Width 400 /Height 400 {words}"
    return drawn(stream(saved(whole, "JPEG2000", irreversible=False), kind))


_MAP = b"""begincmap 1 begincodespacerange <0000> <ffff> endcodespacerange
1 beginbfrange <0003> <0009> <0041> endbfrange endcmap"""
_SYSTEM = "/CIDSystemInfo << /Registry (TEST) /Ordering (TEST) /Supplement 0 >>"
_NAMES = {15: stream(_MAP, f"/Type /CMap /CMapName /TEST /WMode 0 {_SYSTEM}")}
_ONE_BYTE = b"""begincmap 1 begincodespacerange <00> <ff> endcodespacerange
1 beginbfrange <21> <26> <0054> endbfrange endcmap"""
_DOWN = b"""/WMode 1 def begincmap 1 begincodespacerange <0000> <ffff> endcodespacerange
1 begincidrange <0000> <00ff> 0 endcidrange endcmap"""
_DRAWN = (
    "/Subtype /Type3 /FontBBox [0 0 1000 1000] /FontMatrix [0.001 0 0 0.001 0 0] /FirstChar 49"
    " /LastChar 49 /Widths [1000] /CharProcs << /one 20 0 R >> /Encoding << /Differences [49 /one] >>"
    " /BaseFont /TEST /FontDescriptor << /Type /FontDescriptor /Flags 4 >>"
)
_SIZES = "/XHeight 500 /StemH 80 /AvgWidth 500 /MaxWidth 900 /Leading 90 /MissingWidth 500"
_LOOK = (
    "<< /Type /FontDescriptor /Flags 32 /FontBBox [0 0 1000 1000] /Ascent 700 /Descent -200"
    f" /CapHeight 700 /ItalicAngle 0 /StemV 80 {_SIZES} >>"
)
_SAMPLES = "/FunctionType 0 /Domain [0 1] /Range [0 1] /Size [4] /BitsPerSample 8 /Order 1"
_ROWS_OF_PNG = b"".join(
    b"\2" + b"".join(bytes([one] * 3) for one in PIXELS[at : at + 400])
    for at in range(0, len(PIXELS), 400)
)
_PNG_WORDS = "<< /Predictor 15 /Colors 3 /BitsPerComponent 8 /Columns 400 >>"
_FAX = FAX_WORDS.replace("/K -1", "/K 0 /EndOfLine true /EncodedByteAlign false /EndOfBlock false")
_MARKS = "/MK << /R 90 /BG [0.2 0.9 0.9] /BC [0 0 0] >> /BS << /W 9 /S /D /D [9 9] >>"

WORDS: dict[str, bytes] = {
    "paper in measured grey": paper(
        b"0.8", f"[/CalGray << {WHITE} /BlackPoint [0 0 0] /Gamma 4 >>]"
    ),
    "paper in measured colours": paper(
        b"1 1 0.5",
        f"[/CalRGB << {WHITE} /BlackPoint [0 0 0] /Gamma [2.2 2.2 2.2]"
        " /Matrix [0.41 0.21 0.02 0.36 0.72 0.12 0.18 0.07 0.95] >>]",
    ),
    "paper in Lab": paper(
        b"80 60 20", f"[/Lab << {WHITE} /BlackPoint [0 0 0] /Range [-50 50 -50 50] >>]"
    ),
    "paper with a profile": paper(
        b"1 1 0.5",
        "[/ICCBased 20 0 R]",
        {20: stream(b"", "/N 3 /Alternate /DeviceRGB /Range [0 1 0 1 0 1]")},
    ),
    "paper from a table": paper(b"1", "[/Indexed /DeviceRGB 1 <000000ffff80>]"),
    "paper in four colours": paper(b"0 0 0.5 0", "/DeviceCMYK"),
    "tiles without a colour": named(
        b"/TESTC cs 0.2 0.5 0.5 /P1 scn " + FULL,
        "/ColorSpace << /TESTC [/Pattern /DeviceRGB] >> /Pattern << /P1 13 0 R >>",
        {
            13: stream(
                b"0 0 20 20 re f",
                "/Type /Pattern /PatternType 1 /PaintType 2 /TilingType 1 /BBox [0 0 30 30]"
                " /XStep 40 /YStep 40 /Matrix [2 0 0 1 0 0] /Resources << >>",
            )
        },
    ),
    "state with a mask in three colours": covered("/DeviceRGB", "/BC [1 1 1] /TR /Identity"),
    "state with a mask that is turned": covered("/DeviceGray", "/BC [0.5] /TR 21 0 R"),
    "state that turns each colour": in_state(
        "/TR [21 0 R 21 0 R 21 0 R 21 0 R]", b"0.9 g " + FULL + b" 0.1 g " + NUMBER[4:], {21: TURN}
    ),
    "state that turns all colours": in_state(
        "/TR /Identity /TR2 21 0 R", b"0.9 g " + FULL + b" 0.1 g " + NUMBER[4:], {21: TURN}
    ),
    "state with lines": in_state(
        "/LW 20 /LJ 1 /LC 1 /ML 3 /CA 0.5 /ca 0.5 /D [[40 30] 5] /AIS false /TK true /OP true /op false"
        " /OPM 1 /BM [/Multiply /Normal]",
        b"20 20 300 300 re S 1 0 0 rg 100 100 300 300 re B " + NUMBER,
    ),
    "gradient in a frame, along a line": gradient(
        "/ShadingType 2 /Coords [200 0 400 0] /Domain [0 1] /Extend [true false]",
        "<< /FunctionType 2 /Domain [0 1] /C0 [0] /C1 [0.9] /N 1 /Range [0 1] >>",
    ),
    "gradient in a frame, around a point": gradient(
        "/ShadingType 3 /Coords [300 400 50 300 400 200] /Domain [0 1] /Extend [true false]",
        "<< /FunctionType 3 /Domain [0 1] /Functions [22 0 R 22 0 R] /Bounds [0.5]"
        " /Encode [0 1 1 0] /Range [0 1] >>",
    ),
    "gradient in a frame, by a function": named(
        b"/Pattern cs /P1 scn " + FULL,
        "/Pattern << /P1 << /PatternType 2 /Shading 21 0 R >> >>",
        {
            21: b"<< /ShadingType 1 /Matrix [300 0 0 300 100 100] /Domain [0 1 0 1] /Function 22 0 R"
            b" /ColorSpace /DeviceGray /Background [0.4] /BBox [50 50 350 350] /AntiAlias false >>",
            22: stream(
                bytes([0, 99, 200, 50]),
                "/FunctionType 0 /Domain [0 1 0 1] /Range [0 1] /Size [2 2] /BitsPerSample 8",
            ),
        },
    ),
    "gradient in a frame, between corners": gradient(
        "/ShadingType 4 /BitsPerFlag 8 /BitsPerCoordinate 8 /BitsPerComponent 8"
        " /Decode [0 595 0 842 0 1]",
        data=bytes([0, 0, 0, 0, 0, 255, 0, 200, 0, 0, 255, 90]),
    ),
    "gradient in a frame, in a grid": gradient(
        "/ShadingType 5 /VerticesPerRow 2 /BitsPerCoordinate 8 /BitsPerComponent 8"
        " /Decode [0 595 0 842 0 1]",
        data=bytes([0, 0, 0, 200, 0, 200, 0, 200, 90, 200, 200, 0]),
    ),
    "gradient in three colours": named(
        b"/Pattern cs /P1 scn " + FULL,
        "/Pattern << /P1 << /PatternType 2 /Shading 21 0 R >> >>",
        {
            21: b"<< /ShadingType 2 /ColorSpace /DeviceRGB /Coords [200 0 400 0]"
            b" /Background [0.5 0.2 0.2] /Function [22 0 R 22 0 R 23 0 R] >>",
            22: POWER,
            23: stream(bytes([255, 200, 99, 0]), f"{_SAMPLES} /Encode [0 3] /Decode [0 0.8]"),
        },
    ),
    "colours that are mixed already": _matte(),
    "see-through JPEG 2000": _see_through_jpeg_2000(),
    "smooth picture": drawn(picture(zlib.compress(PIXELS), f"{DEFLATE} /Interpolate true")),
    "JPEG with its own colours": drawn(
        picture(
            zlib.compress(saved(Image.merge("RGB", [CHECKED] * 3), "JPEG")),
            "/Filter [/FlateDecode /DCTDecode] /DecodeParms [null << /ColorTransform 1 >>]",
            8,
            "/DeviceRGB",
        )
    ),
    "JPEG in four colours": drawn(
        picture(
            saved(Image.merge("CMYK", [Image.new("L", CHECKED.size)] * 3 + [CHECKED]), "JPEG"),
            "/Filter /DCTDecode /Decode [1 0 1 0 1 0 1 0]",
            8,
            "/DeviceCMYK",
        )
    ),
    "PNG in three colours": drawn(
        picture(
            zlib.compress(_ROWS_OF_PNG), f"{DEFLATE} /DecodeParms {_PNG_WORDS}", 8, "/DeviceRGB"
        )
    ),
    "picture with a hidden colour": named(
        b"1 0 0 rg " + FULL + b" " + SCAN,
        "/XObject << /X10 10 0 R >>",
        {10: picture(zlib.compress(PIXELS), f"{DEFLATE} /Mask [0 99]")},
    ),
    "LZW with all its words": drawn(
        picture(lzw(PIXELS), "/Filter /LZWDecode /DecodeParms << /EarlyChange 1 >>")
    ),
    "fax with all its words": drawn(
        picture(
            packed(CHECKED.convert("1"), "each row alone"),
            _FAX.replace(">>", "/DamagedRowsBeforeError 0 >>"),
            1,
        )
    ),
    "fax whose rows begin with a byte": drawn(
        picture(
            b"\x80" * 400,
            _FAX.replace("/K 0", "/K -1").replace("n false", "n true") + " /Decode [1 0]",
            1,
        )
    ),
    "form of a group": drawn(
        stream(
            b"/G1 gs 0 0 1 1 re f 0.3 0.3 0.5 0.5 re f",
            "/Type /XObject /Subtype /Form /FormType 1 /BBox [0 0 1 1] /Matrix [0.5 0 0 0.5 0 0]"
            " /Group << /Type /Group /S /Transparency /CS /DeviceRGB /I true /K true >>"
            " /Resources << /ExtGState << /G1 << /ca 0.5 >> >> >>",
        )
    ),
    "page of a group": pdf(
        NUMBER, "/UserUnit 1 /Group << /S /Transparency /CS /DeviceRGB /I true /K false >>"
    ),
    "lines from top to bottom": written(
        COMPOSED.replace("Identity-H", "Identity-V"),
        PACKED,
        "/CIDToGIDMap /Identity /DW2 [700 -800] /W2 [3 [-500 300 800 -600 300 800] 6 8 -900 300 700]",
    ),
    "lines from top to bottom by a map": written(
        COMPOSED.replace("/Identity-H", "20 0 R"),
        PACKED,
        "/CIDToGIDMap /Identity",
        others={20: stream(_DOWN, f"/Type /CMap /CMapName /TEST /WMode 1 {_SYSTEM}")},
    ),
    "font with two bytes and no file": written(
        f"{COMPOSED} /ToUnicode 15 0 R", names="", others=_NAMES
    ).replace(b"/AAAAAA+TEST", b"/Arial"),
    "font whose letters have other names": written(
        f"{SIMPLE.replace('/Widths', '/Encoding 20 0 R /ToUnicode 15 0 R /Widths')}",
        PACKED,
        others={
            15: stream(_ONE_BYTE),
            20: b"<< /BaseEncoding /WinAnsiEncoding /Differences [33 /g1 /g2 /g3 /g4 /g5] >>",
        },
    ).replace(b"/Flags 4", b"/Flags 32"),
    "font with all its sizes": font(
        "/Subtype /Type1 /BaseFont /Helvetica /FirstChar 49 /LastChar 52 /Widths [900 900 900 900]"
        f" /Encoding /WinAnsiEncoding /FontDescriptor {_LOOK}",
        NUMBER,
        {},
    ),
    "drawn letter with a look": font(
        _DRAWN, text(50, 500, "11", size=90), {20: stream(b"1000 0 d0 0 0 300 900 re f")}
    ),
    "fields with colours": fields(
        f"/FT /Tx /V (1234) /Q 1 {_MARKS}",
        "/FT /Tx /V (1234) /Ff 16777216 /MaxLen 8 /MK << /BG [0.9] >>",
        "/FT /Btn /Ff 65536 /MK << /CA (TEST) /RC (TEST) /AC (TEST) /BG [0.5 0 0 0] /TP 2"
        " /I 11 0 R /RI 11 0 R /IX 11 0 R /IF << /SW /A /S /P /A [0.5 0.5] /FB false >> >>",
        "/FT /Tx /V (1234) /DA (/F 40 Tf 1 g) /MK << /BG [0 0 0] >>",
    ),
    "fields with lists": fields(
        "/FT /Ch /Opt [(1111) (2222) (3333)] /V (2222) /I [1] /TI 1",
        "/FT /Ch /Opt [[(1) (1111)] [(2) (2222)]]",
        "/FT /Ch /Ff 131072 /Opt [(1111) (2222)] /V (2222)",
    ),
    "field in another font": fields("/FT /Tx /V (1234)", font="Courier"),
    "field with all words from above": _field_with_all_from_above(),
    "notes with all words": _notes(),
}
ALL = FILES | WORDS
