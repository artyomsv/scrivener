"""T-DOC-18: a font or picture that breaks is found, also where PDFium draws it white and says nothing."""

import base64
import io
import struct
import time
import zlib
from collections.abc import Callable, Mapping
from typing import Any

import pytest
from PIL import Image
from pypdfium2 import PdfDocument

from docproc import load_sheet, lost_parts
from docproc.pdf_copy import Broken, PdfCopy, Ref
from tests.pdfs import pdf, stream, text
from tests.samples import MEASURED, ROOT
from tests.test_lost_parts import SIDE, WHOLE, dark, fax, is_shown, jbig2_scan
from tests.test_page_image import SCAN, SCANS, saved, scan

MADE = ROOT / "testdata" / "made"
DEFLATE = "/Filter /FlateDecode"


# --- Fonts


def made_font() -> bytes:
    """The letters of the made letter. They are signs that no other font has at these numbers."""
    file = io.BytesIO()
    PdfDocument(MADE / "TEST-letter.pdf").save(file)
    copy = PdfCopy(file.getvalue())
    for number in range(1, copy.free):
        words = copy.get(Ref(number))
        if isinstance(words, dict) and b"/FontFile2" in words:
            return copy.unpacked(words[b"/FontFile2"], 1_000_000)
    raise AssertionError


FONT = made_font()
PACKED = zlib.compress(FONT)
SIMPLE = (
    f"/Subtype /TrueType /FirstChar 0 /LastChar 127 /FontDescriptor 11 0 R /Widths [{'600 ' * 128}]"
)
COMPOSED = "/Subtype /Type0 /Encoding /Identity-H /DescendantFonts [13 0 R]"


def written(
    kind: str = SIMPLE,
    file: bytes | None = None,
    more: str = "",
    names: str = "/FontFile2 12 0 R",
    others: Mapping[int, bytes] | None = None,
) -> bytes:
    """A page with some letters in this font. Without a "file" its object is missing."""
    look = "/Flags 4 /FontBBox [-183 -235 1287 928] /Ascent 759 /Descent -240 /ItalicAngle 0"
    system = "<< /Registry (Adobe) /Ordering (Identity) /Supplement 0 >>"
    inner = f"/Subtype /CIDFontType2 /CIDSystemInfo {system} /DW 600 /FontDescriptor 11 0 R {more}"
    objects = {
        3: f"<< /Type /Font /BaseFont /AAAAAA+TEST {kind} >>".encode(),
        11: f"<< /Type /FontDescriptor /FontName /AAAAAA+TEST {look} /StemV 87 {names} >>".encode(),
        13: f"<< /Type /Font /BaseFont /AAAAAA+TEST {inner} >>".encode(),
    }
    objects |= others or {}
    if file is not None:
        objects[12] = stream(file, DEFLATE if file[:1] == b"x" else "")
    letters = b"BT /F 90 Tf 50 500 Td <0003000400050006000700080009> Tj ET"
    return pdf(letters if "Type0" in kind else text(50, 500, "!#$%&", size=90), "", objects)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("kind", [SIMPLE, COMPOSED])
@pytest.mark.parametrize(
    "file",
    [None, b"", b"TEST" * 99, PACKED[:200], PACKED[: len(PACKED) // 2], FONT[:400], FONT[:12_000]],
)
def test_a_font_that_breaks_is_found(kind: str, file: bytes | None) -> None:
    """PDFium draws other signs, or none, and a person would read a wrong number."""
    good = written(kind, PACKED)
    assert is_shown(good)
    assert is_shown(written(kind, FONT))

    broken = written(kind, file)
    assert dark(broken) != dark(good)
    assert not is_shown(broken)


@pytest.mark.covers("FR-22")
def test_a_font_that_is_cut_at_its_end_is_found() -> None:
    """PDFium still loads it."""
    assert not is_shown(written(SIMPLE, PACKED[:-900]))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "content",
    [
        written(COMPOSED.replace("13", "20"), PACKED),
        written(COMPOSED.replace("13 0 R", ""), PACKED),
        written(COMPOSED.replace("/Identity-H", "20 0 R"), PACKED),
        written(COMPOSED, PACKED, "/CIDToGIDMap 20 0 R"),
        written(SIMPLE.replace("11", "20"), PACKED),
        pdf(b"BT /Q 90 Tf 50 500 Td (TEST) Tj ET"),
        pdf(b"BT /F 90 Tf 50 500 Td (TEST) Tj ET", "/Resources << /Font << /F 20 0 R >> >>"),
        pdf(
            b"/G1 gs BT 50 500 Td (TEST) Tj ET",
            "/Resources << /ExtGState << /G1 << /Font [20 0 R 90] >> >> >>",
        ),
    ],
    ids=[
        "inner font",
        "no inner font",
        "encoding",
        "map",
        "look",
        "name",
        "font",
        "font of a state",
    ],
)
def test_a_missing_part_of_a_font_is_found(content: bytes) -> None:
    assert not is_shown(content)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "differences",
    ["20 0 R", "22 0 R", "[49 /seven 20 0 R]", "[49 /seven 22 0 R]", "[20 0 R /seven]"],
)
def test_the_signs_that_a_font_changes_must_be_there(differences: str) -> None:
    """Else PDFium draws "1234", and the paper shows "7834"."""

    def page(words: str) -> bytes:
        font = "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding 23 0 R >>"
        objects = {
            3: font.encode(),
            21: b"[49 /seven /eight]",
            22: b"null",
            24: b"/eight",
            23: f"<< /Type /Encoding /Differences {words} >>".encode(),
        }
        return pdf(text(50, 500, "1234", size=90), "", objects)

    plain = pdf(text(50, 500, "7834", size=90))
    good = page("21 0 R")
    # A name stands in its place: PDFium does not follow each reference to one.
    assert not is_shown(page("[49 /seven 24 0 R]"))
    assert dark(good) == dark(plain)
    assert is_shown(good)
    assert dark(page(differences)) != dark(plain)
    assert not is_shown(page(differences))


@pytest.mark.covers("FR-22")
def test_the_widths_of_a_font_must_be_there() -> None:
    widths = "/CIDToGIDMap /Identity /W [0 %s]"
    good = written(COMPOSED, PACKED, widths % "10 0 R", others={10: b"[600 600]"})
    assert is_shown(good)
    assert not is_shown(written(COMPOSED, PACKED, widths % "20 0 R"))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("words", "good"),
    [
        ("/Encoding << /Differences [65 /TEST] >> /CharProcs 13 0 R", True),
        ("/Encoding 14 0 R /CharProcs 13 0 R", True),
        ("/Encoding << /Differences 15 0 R >> /CharProcs 13 0 R", True),
        ("/Encoding 20 0 R /CharProcs 13 0 R", False),
        ("/Encoding << /Differences 20 0 R >> /CharProcs 13 0 R", False),
        ("/Encoding << /Differences [65 20 0 R] >> /CharProcs 13 0 R", False),
        ("/CharProcs 13 0 R", False),
        ("/Encoding << /Differences [65 /TEST] >>", False),
        ("/Encoding << /Differences [65 /TEST] >> /CharProcs 20 0 R", False),
        ("/Encoding << /Differences [65 /TEST] >> /CharProcs << >>", False),
    ],
)
def test_drawn_letters_need_their_names(words: str, good: bool) -> None:
    """Without them the whole text is gone."""
    font = "/Type /Font /Subtype /Type3 /FontBBox [0 0 1000 1000] /FontMatrix [0.001 0 0 0.001 0 0]"
    objects = {
        3: f"<< {font} /FirstChar 65 /LastChar 65 /Widths [1000] {words} >>".encode(),
        12: stream(b"1000 0 d0 0 0 900 900 re f"),
        13: b"<< /TEST 12 0 R >>",
        14: b"<< /Differences 15 0 R >>",
        15: b"[65 /TEST]",
    }
    content = pdf(text(50, 500, "A", size=90), "", objects)

    assert (dark(content) > 0) == good
    assert is_shown(content) == good


BASE = "/BaseEncoding /WinAnsiEncoding"


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "signs",
    [
        "/WinAnsiEncoding",
        f"<< {BASE} /Differences [49 /one] >>",
        "<< /Differences [49 /one] >>",  # PDFium then takes usual names
        f"<< {BASE} /Differences [49 /one 55 /seven] >>",
        "<< /Differences [49 /one 55 /one 55 /seven] >>",  # the last name counts
    ],
)
def test_a_drawn_sign_that_only_has_a_width_is_found(signs: str) -> None:
    """The page shows "1" in place of "17"."""
    kind = "/Type /Font /Subtype /Type3 /FontBBox [0 0 1000 1000] /FontMatrix [0.001 0 0 0.001 0 0]"
    widths = "/FirstChar 49 /LastChar 55 /Widths [1000 0 0 0 0 0 1000]"

    def page(signs: str, letters: str) -> bytes:
        words = f"{kind} {widths} /Encoding {signs} /CharProcs << {letters} >>"
        objects = {3: f"<< {words} >>".encode(), 12: stream(b"1000 0 d0 0 0 900 900 re f")}
        return pdf(text(50, 500, "17", size=90), "", objects)

    good = page(f"<< {BASE} /Differences [49 /one 55 /seven] >>", "/one 12 0 R /seven 12 0 R")
    lost = page(signs, "/one 12 0 R")
    assert dark(good) > 1.9 * dark(lost) > 0
    assert is_shown(good)
    assert not is_shown(lost)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("kind", [SIMPLE, COMPOSED])
def test_a_font_that_a_state_sets_is_found(kind: str) -> None:
    """The font is good, but PDFium takes Helvetica. So the signs are wrong, or there are none."""

    def page(draw: bytes) -> bytes:
        signs = b"<00030004000500060007>" if kind == COMPOSED else b"(!#$%&)"
        names = "/Font << /F 3 0 R >> /ExtGState << /G1 << /Font [3 0 R 90] >> /G2 << /LW 1 >> >>"
        content = b"BT " + draw + b" 50 500 Td " + signs + b" Tj ET"
        return written(kind, PACKED, others={8: stream(content)}).replace(
            b"/Resources << /Font << /F 3 0 R ", f"/Resources << {names} /PTEX.TEST << ".encode(), 1
        )

    good = page(b"/F 90 Tf /G2 gs")
    assert dark(good) > 0
    assert is_shown(good)
    assert dark(page(b"/G1 gs")) != dark(good)
    assert not is_shown(page(b"/G1 gs"))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("other", [3, 14])
def test_a_font_is_looked_at_for_each_form_that_names_it(other: int) -> None:
    """The same form writes with the font of the page, and with one whose file is not there."""
    words = "/Type /XObject /Subtype /Form /BBox [-9999 -9999 9999 9999]"
    names = f"/Resources << /Font << /F {other} 0 R >> /XObject << /X10 10 0 R >> >>"
    look = (
        "/Flags 4 /FontBBox [-183 -235 1287 928] /Ascent 759 /Descent -240 /ItalicAngle 0 /StemV 87"
    )

    def page(draw: bytes) -> bytes:
        others = {
            8: stream(draw),
            10: stream(text(50, 500, "!#$%&", size=90), words),
            11: f"<< /Type /FontDescriptor /FontName /AAAAAA+TEST {look} /FontFile2 12 0 R >>".encode(),
            14: f"<< /Type /Font /BaseFont /AAAAAA+TEST {SIMPLE} >>".replace("11", "15").encode(),
            15: f"<< /Type /FontDescriptor /FontName /AAAAAA+TEST {look} /FontFile2 20 0 R >>".encode(),
            16: stream(b"1 0 0 1 0 -300 cm /X10 Do", f"{words} {names}"),
        }
        content = written(SIMPLE, PACKED, others=others)
        return content.replace(b"/X6 6 0 R", b"/X10 10 0 R /X16 16 0 R", 1)

    good = other == 3
    assert (dark(page(b"/X10 Do /X16 Do")) == 2 * dark(page(b"/X10 Do"))) == good
    assert is_shown(page(b"/X10 Do"))
    assert is_shown(page(b"/X10 Do /X16 Do")) == good


@pytest.mark.covers("FR-22")
def test_the_map_of_a_font_must_be_whole() -> None:
    signs = zlib.compress(b"".join(struct.pack(">H", at) for at in range(3_000)))

    def page(data: bytes) -> bytes:
        return written(COMPOSED, PACKED, "/CIDToGIDMap 10 0 R", others={10: stream(data, DEFLATE)})

    assert is_shown(page(signs))
    assert not is_shown(page(signs[: len(signs) // 2]))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("name", ["83pv-RKSJ", "90pv-RKSJ", "KSCpc-EUC"])
def test_three_maps_of_letters_exist_only_for_lines_from_left_to_right(name: str) -> None:
    for way, good in (("H", True), ("V", False)):
        kind = COMPOSED.replace("Identity-H", f"{name}-{way}")
        assert is_shown(written(kind, PACKED, "/CIDToGIDMap /Identity")) == good


@pytest.mark.covers("FR-22")
def test_a_font_that_stands_in_the_list_itself_is_checked_too() -> None:
    """Some programs give it no number of its own."""

    font = f"<< /Type /Font /BaseFont /AAAAAA+T#45ST {SIMPLE} >>".encode()
    for file, good in ((PACKED, True), (b"TEST" * 99, False)):
        assert is_shown(written(SIMPLE, file).replace(b"/F 3 0 R", b"/F " + font, 1)) == good


def test_a_font_without_a_file_is_no_fault() -> None:
    """Many good files name only a font that each reader has."""
    plain = SIMPLE.replace("/Widths", "/Encoding /WinAnsiEncoding /Widths")
    content = written(plain, names="").replace(b"/AAAAAA+TEST", b"/TEST")
    assert is_shown(content)
    # This name says that the file brings its letters.
    assert not is_shown(written(plain, names=""))
    assert not is_shown(content.replace(b"/Encoding /WinAnsiEncoding", b""))
    assert not is_shown(content.replace(b"/LastChar 127", b"/LastChar 128"))  # widths are missing
    # PDFium takes the letters from this map when the font does not say them. Nobody asks if it does.
    assert not is_shown(written(SIMPLE + " /ToUnicode 20 0 R", PACKED))
    size = {12: stream(PACKED, f"{DEFLATE} /Length1 20 0 R")}
    assert is_shown(written(SIMPLE, others=size))  # PDFium does not need it
    assert is_shown(pdf(b"BT /Helv 90 Tf 50 500 Td (TEST) Tj ET"))  # PDFium takes the right one


# --- Pictures. PDFium fills the missing rows with 0

CHECKED = Image.frombytes(
    "L",
    (SIDE, SIDE),
    bytes(255 * ((x // 20 + y // 20) % 2) for y in range(SIDE) for x in range(SIDE)),
)
PIXELS = CHECKED.tobytes()
FAX = fax()
FAX_WORDS = f"/Filter /CCITTFaxDecode /DecodeParms << /K -1 /Columns {SIDE} /Rows {SIDE} >>"


def picture(data: bytes, words: str, bits: int = 8, space: str = "/DeviceGray") -> bytes:
    kind = "/ImageMask true" if space == "mask" else f"/ColorSpace {space}"
    size = f"/Width {SIDE} /Height {SIDE} /BitsPerComponent {bits}"
    return stream(data, f"/Type /XObject /Subtype /Image {size} {kind} {words}")


def alone(one: bytes) -> bytes:
    return pdf(SCAN, "", {10: one}, (10,))


def as_mask(one: bytes, kind: str) -> bytes:
    """The picture is black, and the mask has the letters."""
    black = picture(zlib.compress(bytes(SIDE * SIDE)), f"{DEFLATE} /{kind} 11 0 R")
    return pdf(SCAN, "", {10: black, 11: one}, (10,))


def lzw(data: bytes) -> bytes:
    """Only codes of 9 bits. The code 256 starts again before they need more."""
    codes: list[int] = []
    for at in range(0, len(data), 250):
        codes += [256, *data[at : at + 250]]
    bits = "".join(f"{code:09b}" for code in [*codes, 257])
    return int(bits.ljust(-len(bits) // 8 * -8, "0"), 2).to_bytes(-(-len(bits) // 8))


TURNED = "/Decode [1 0]"
WHITE_WHEN_CUT: dict[str, Callable[[int | None], bytes]] = {
    "deflate, turned": lambda cut: alone(
        picture(zlib.compress(PIXELS)[:cut], f"{DEFLATE} {TURNED}")
    ),
    "deflate, too short": lambda cut: alone(
        picture(zlib.compress(PIXELS[: cut and 20_000]), f"{DEFLATE} {TURNED}")
    ),
    "deflate, printing colours": lambda cut: alone(
        picture(zlib.compress(PIXELS * 4)[:cut], DEFLATE, space="/DeviceCMYK")
    ),
    "deflate as a soft mask": lambda cut: as_mask(
        picture(zlib.compress(PIXELS)[:cut], DEFLATE), "SMask"
    ),
    "not packed": lambda cut: alone(picture(PIXELS[: cut and 20_000], TURNED)),
    "not packed, as a soft mask": lambda cut: as_mask(
        picture(PIXELS[: cut and 20_000], ""), "SMask"
    ),
    "text form": lambda cut: alone(
        picture(
            base64.a85encode(PIXELS[: cut and 20_000]) + b"~>", f"/Filter /ASCII85Decode {TURNED}"
        )
    ),
    "old packing": lambda cut: alone(
        picture(lzw(PIXELS)[: cut and 20_000], f"/Filter /LZWDecode {TURNED}")
    ),
    "fax, turned": lambda cut: alone(picture(FAX[: cut and 6_000], f"{FAX_WORDS} {TURNED}", 1)),
    "fax that is painted": lambda cut: alone(picture(FAX[: cut and 6_000], FAX_WORDS, 1, "mask")),
    "fax as a mask": lambda cut: as_mask(
        picture(FAX[: cut and 6_000], FAX_WORDS, 1, "mask"), "Mask"
    ),
    "fax as a soft mask": lambda cut: as_mask(picture(FAX[: cut and 6_000], FAX_WORDS, 1), "SMask"),
}


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("kind", WHITE_WHEN_CUT)
def test_a_picture_that_is_white_from_its_break_on_is_found(kind: str) -> None:
    whole, broken = WHITE_WHEN_CUT[kind](None), WHITE_WHEN_CUT[kind](200)
    assert is_shown(whole)

    assert dark(whole) > 2 * dark(broken)
    assert not is_shown(broken)


@pytest.mark.covers("FR-22")
def test_changed_bytes_in_a_deflate_picture_are_found() -> None:
    noise = zlib.compress(bytes(at * at % 251 for at in range(SIDE * SIDE)), 0)
    middle = len(noise) // 2
    broken = noise[:middle] + bytes([noise[middle] ^ 255]) + noise[middle + 1 :]
    assert is_shown(alone(picture(noise, DEFLATE)))
    assert not is_shown(alone(picture(broken, DEFLATE)))
    # Many programs write a picture without the word for its end. All rows are there.
    packer = zlib.compressobj()
    open_end = packer.compress(PIXELS) + packer.flush(zlib.Z_SYNC_FLUSH)
    assert is_shown(alone(picture(open_end, DEFLATE)))


@pytest.mark.covers("FR-22")
def test_a_fax_with_a_sign_for_each_row_needs_no_end() -> None:
    """The older form. A fax machine writes it."""
    tiff = saved(CHECKED.convert("1"), "TIFF", compression="group3")
    with Image.open(io.BytesIO(tiff)) as one:
        tags: Any = vars(one)["tag_v2"]
        data = tiff[tags[273][0] :][: tags[279][0]]
    words = FAX_WORDS.replace("/K -1", "/K 0") + TURNED

    assert is_shown(alone(picture(data, words, 1)))
    assert not is_shown(alone(picture(data[: len(data) // 2], words, 1)))
    assert is_shown(alone(picture(FAX[:-3], FAX_WORDS, 1)))  # all rows are there


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("kind", ["fax", "fax as a mask", "PNG"])
def test_the_words_for_the_packing_are_in_a_list_when_the_packing_is(kind: str) -> None:
    """PDFium does not read them when only one of both is a list. A fax then has other lines."""
    rows = b"".join(b"\2" + PIXELS[at : at + SIDE] for at in range(0, len(PIXELS), SIDE))

    def page(name: str, words: str) -> bytes:
        words = f"/Filter {name} /DecodeParms {words}"
        if kind == "PNG":
            return alone(picture(zlib.compress(rows), words))
        if kind == "fax":
            return alone(picture(FAX, words, 1))
        return as_mask(picture(FAX, words, 1, "mask"), "Mask")

    name, words = "/CCITTFaxDecode", FAX_WORDS.split("/DecodeParms ")[1]
    if kind == "PNG":
        name, words = "/FlateDecode", f"<< /Predictor 15 /Columns {SIDE} >>"
    good = page(name, words)
    assert is_shown(good)
    assert is_shown(page(f"[{name}]", f"[{words}]"))
    for one in (page(f"[{name}]", words), page(name, f"[{words}]")):
        assert abs(dark(one) - dark(good)) > 10_000
        assert not is_shown(one)
    assert dark(page(f"[{name}]", f"[{words}]")) == dark(good)


@pytest.mark.covers("FR-22")
def test_two_packings_need_two_words() -> None:
    words = FAX_WORDS.split("/DecodeParms ")[1]
    both = "/Filter [/ASCIIHexDecode /CCITTFaxDecode] /DecodeParms"
    good, short = (
        alone(picture(FAX.hex().encode() + b">", f"{both} {one}", 1))
        for one in (f"[null {words}]", f"[{words}]")
    )
    assert dark(good) > 2 * dark(short)
    assert is_shown(good)
    assert not is_shown(short)


@pytest.mark.covers("FR-22")
def test_a_row_of_lzw_has_the_size_that_its_packing_says() -> None:
    """All bytes are there, but PDFium mixes up the pixels."""

    def page(words: str) -> bytes:
        before = b"".join(
            bytes(PIXELS[at + x] - (PIXELS[at + x - 1] if x else 0) & 255 for x in range(SIDE))
            for at in range(0, len(PIXELS), SIDE)
        )
        words = f"/Filter /LZWDecode /DecodeParms << /Predictor 2 {words} >>"
        return alone(picture(lzw(before), words))

    good = page(f"/Columns {SIDE}")
    assert dark(good) == dark(alone(picture(PIXELS, "")))
    assert is_shown(good)
    for words in ("", "/Columns 200", f"/Columns {SIDE} /Colors 3"):
        assert dark(page(words)) != dark(good)
        assert not is_shown(page(words))


@pytest.mark.covers("FR-22")
def test_a_jpeg_2000_is_no_plain_mask_and_says_what_is_see_through() -> None:
    def page(mode: str, words: str) -> bytes:
        whole = Image.merge(mode, [CHECKED] * len(mode))
        size = f"/Width {SIDE} /Height {SIDE} /BitsPerComponent 8"
        words = f"/Type /XObject /Subtype /Image {size} /Filter /JPXDecode {words}"
        return alone(stream(saved(whole, "JPEG2000"), words))

    assert is_shown(page("RGBA", "/ColorSpace /DeviceRGB /SMaskInData 1"))
    assert is_shown(page("LA", "/ColorSpace /DeviceGray"))
    # PDFium draws what is see-through as if it were not.
    assert not is_shown(page("LA", "/ColorSpace /DeviceGray /SMaskInData 1"))
    assert not is_shown(page("RGBA", "/ColorSpace /DeviceRGB /SMaskInData 2"))
    # Without a colour space PDFium does not turn the colours.
    assert is_shown(page("L", ""))
    assert not is_shown(page("L", "/Decode [1 0]"))
    # Three colours have no place in a table.
    table = f"/ColorSpace [/Indexed /DeviceGray 255 <{bytes(range(256)).hex()}>]"
    assert is_shown(page("L", table))
    assert not is_shown(page("RGB", table))
    # PDFium stops here. So nobody draws it to look at it.
    copy = PdfCopy(page("LA", "/ImageMask true"))
    with pytest.raises(Broken):
        load_sheet._check_colours_of_jpx(copy, copy.words(Ref(10)), bytes([7]))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("place", ["page", "form"])
def test_a_colour_in_place_of_another_one_has_as_many_numbers(place: str) -> None:
    """PDFium then reads 3 or 4 bytes for each pixel in place of 1."""
    white = "<< /WhitePoint [0.95 1 1.08] >>"

    def page(space: str, more: str = "", data: bytes = zlib.compress(PIXELS)) -> bytes:
        size = f"/Width {SIDE} /Height {SIDE} /BitsPerComponent 8 /ColorSpace /DeviceGray"
        one = stream(data, f"/Type /XObject /Subtype /Image {size} {more or DEFLATE}")
        spaces = f"/ColorSpace << /DefaultGray {space} >>"
        if place == "page":
            return pdf(SCAN, f"/Resources << {spaces} /XObject << /X10 10 0 R >> >>", {10: one})
        inner = stream(
            SCAN, "/Subtype /Form /BBox [0 0 595 842] /Resources << /XObject << /X10 10 0 R >> >>"
        )
        return pdf(
            b"/X11 Do",
            f"/Resources << {spaces} /XObject << /X11 11 0 R >> >>",
            {10: one, 11: inner},
        )

    good = page(f"[/CalGray {white}]")
    assert is_shown(good)
    for space in (f"[/CalRGB {white}]", "/DeviceCMYK"):
        assert dark(page(space)) != dark(good)
        assert not is_shown(page(space))
    assert not is_shown(page("[/Indexed /DeviceGray 1 <ff00>]"))
    # A JPEG 2000 says itself how many bits it has. But PDFium looks only at the PDF: the page gets white.
    grey = saved(Image.new("L", (SIDE, SIDE), 100), "JPEG2000")
    whole = page(f"[/CalGray {white}]", "/Filter /JPXDecode", grey)
    lost = whole.replace(b"/BitsPerComponent 8", b"                   ")
    assert dark(whole) > 50_000
    assert dark(lost) == 0
    assert is_shown(whole)
    assert not is_shown(lost)


@pytest.mark.covers("FR-22")
def test_a_jpeg_2000_with_4_bits_and_a_table_of_colours_says_4() -> None:
    """Some programs write it so. The numbers count in the bits of the picture."""
    places = bytes(x * 16 // SIDE for _ in range(SIDE) for x in range(SIDE))
    table = bytes(255 - at * 17 for at in range(16)).hex()

    def page(bits: int, data: bytes) -> bytes:
        size = f"/Width {SIDE} /Height {SIDE} /BitsPerComponent {bits} /Filter /JPXDecode"
        words = f"{size} /ColorSpace [/Indexed /DeviceGray 15 <{table}>]"
        return alone(stream(data, f"/Type /XObject /Subtype /Image {words}"))

    # The middle of 8 bits is 128 and that of 4 bits is 8. So each number moves by 120.
    moved = Image.frombytes("L", (SIDE, SIDE), bytes(one + 120 for one in places))
    data = bytearray(saved(moved, "JPEG2000"))
    data[data.index(b"\xff\x4f\xff\x51") + 42] = 3
    right = dark(alone(picture(bytes(255 - one * 17 for one in places), "")))
    assert dark(page(4, bytes(data))) == right
    assert is_shown(page(4, bytes(data)))
    assert dark(page(8, bytes(data))) != right
    assert not is_shown(page(8, bytes(data)))
    eight = saved(Image.frombytes("L", (SIDE, SIDE), places), "JPEG2000")
    assert dark(page(4, eight)) == 0
    assert not is_shown(page(4, eight))


@pytest.mark.covers("FR-22")
def test_a_jpeg_without_its_end_is_found() -> None:
    """PDFium draws the rest grey."""
    whole = saved(CHECKED, "JPEG")
    assert whole.endswith(b"\xff\xd9")
    good, cut = (alone(scan("DCTDecode", one)) for one in (whole, whole[: len(whole) // 2]))
    assert dark(good) > 1.5 * dark(cut)
    assert is_shown(good)
    assert not is_shown(cut)
    assert is_shown(alone(scan("DCTDecode", whole + b"\n\0TEST")))
    # A small picture in front has an end too.
    small = b"\xff\xe1" + (2 + len(whole)).to_bytes(2) + whole
    assert is_shown(alone(scan("DCTDecode", whole[:2] + small + whole[2:])))
    cut_behind = whole[:2] + small + whole[2 : len(whole) // 2]
    assert not is_shown(alone(scan("DCTDecode", cut_behind)))


SPACES = {
    "/DeviceRGB": 3,
    "/DeviceCMYK": 4,
    "[/CalRGB << /WhitePoint [0.95 1 1.08] >>]": 3,
    "[/Lab << /WhitePoint [0.95 1 1.08] >>]": 3,
    "[/Indexed /DeviceRGB 1 <000000ffffff>]": 1,
    "[/ICCBased 11 0 R]": 3,
    "[/Separation /TEST /DeviceGray 12 0 R]": 1,
    "[/DeviceN [/TESTA /TESTB] /DeviceGray 13 0 R]": 2,
}


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("space", SPACES)
@pytest.mark.parametrize("ahead", [False, True])
def test_the_rows_of_each_kind_of_colour_are_counted(space: str, ahead: bool) -> None:
    """ "ahead": each row has one byte more, as in a PNG. Most programs write it so."""
    colours = SPACES[space]
    row = SIDE * colours
    words = f"{DEFLATE} /DecodeParms << /Predictor 15 /Colors {colours} /Columns {SIDE} >>"
    objects = {
        11: stream(b"", "/N 3 /Alternate /DeviceRGB"),
        12: b"<< /FunctionType 2 /Domain [0 1] /C0 [1] /C1 [0] /N 1 >>",
        13: stream(b"{ pop }", "/FunctionType 4 /Domain [0 1 0 1] /Range [0 1]"),
    }

    def page(size: int) -> bytes:
        data = zlib.compress(bytes(size))
        one = picture(data, words if ahead else DEFLATE, space=space)
        return pdf(SCAN, "", objects | {10: one}, (10,))

    size = (row + ahead) * SIDE
    assert is_shown(page(size))
    assert not is_shown(page(size - 1))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("missing", [11, 12, 13, 14])
def test_the_words_of_a_picture_must_be_there(missing: int) -> None:
    """PDFium then unpacks a fax in a wrong way, or turns or changes its colours."""
    words = "/Filter 11 0 R /DecodeParms [12 0 R] /Decode 13 0 R"
    objects = {
        10: picture(FAX, words, 1, "[/Indexed /DeviceGray 1 14 0 R]"),
        11: b"[/CCITTFaxDecode]",
        12: f"<< /K -1 /Columns {SIDE} /Rows {SIDE} >>".encode(),
        13: b"[1 0]",
        14: b"<00ff>",
    }
    good = pdf(SCAN, "", objects, (10,))
    del objects[missing]
    broken = pdf(SCAN, "", objects, (10,))

    assert is_shown(good)
    assert dark(broken) != dark(good)
    assert not is_shown(broken)


@pytest.mark.covers("FR-22")
def test_a_packing_can_say_that_it_needs_no_words() -> None:
    """With two forms of packing, many programs write "null" for the first one."""
    words = f"[null << /K -1 /Columns {SIDE} /Rows {SIDE} >>]"
    filters = "[/ASCIIHexDecode /CCITTFaxDecode]"
    data = FAX.hex().encode() + b">"
    content = alone(picture(data, f"/Filter {filters} /DecodeParms {words}", 1))
    assert dark(content) == dark(alone(picture(FAX, FAX_WORDS, 1)))
    assert is_shown(content)


@pytest.mark.covers("FR-22")
def test_a_fax_without_the_words_for_its_packing_is_found() -> None:
    whole, broken = (
        alone(picture(FAX, f"/Filter /CCITTFaxDecode /DecodeParms {words}", 1))
        for words in (f"<< /K -1 /Columns {SIDE} /Rows {SIDE} >>", "20 0 R")
    )
    assert dark(whole) > 2 * dark(broken)
    assert is_shown(whole)
    assert not is_shown(broken)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("name", ["JPXDecode", "DCTDecode", "FlateDecode", "fax", "JBIG2Decode"])
@pytest.mark.parametrize("size", [(400, 200), (200, 400), (200, 200), (400, 401), (401, 400)])
def test_a_picture_with_another_size_than_the_pdf_says_is_found(
    name: str, size: tuple[int, int]
) -> None:
    """PDFium cuts some of them, and stretches the rest over the whole place."""
    good = {
        "fax": picture(FAX, FAX_WORDS, 1),
        "JBIG2Decode": jbig2_scan(WHOLE),
        "FlateDecode": picture(zlib.compress(PIXELS), DEFLATE),
    }.get(name) or scan(name, saved(CHECKED, "JPEG" if name == "DCTDecode" else "JPEG2000"))
    other = good.replace(b"/Width 400 /Height 400", b"/Width %d /Height %d" % size)
    assert other != good
    assert is_shown(alone(good))
    assert not is_shown(alone(other))


@pytest.mark.covers("FR-22")
def test_a_jpeg_2000_that_pdfium_cuts_is_found() -> None:
    """Only the upper half is black. With half of the height PDFium shows nothing but this half."""
    half = Image.new("L", (SIDE, SIDE), 255)
    half.paste(0, (0, 0, SIDE, SIDE // 2))
    good = alone(scan("JPXDecode", saved(half, "JPEG2000")))
    cut = good.replace(b"/Height 400", b"/Height 200")
    assert dark(cut) > 1.5 * dark(good)
    assert is_shown(good)
    assert not is_shown(cut)


TILES = saved(
    Image.new("L", (SIDE, SIDE), 255), "JPEG2000", tile_size=(200, 200), irreversible=True
)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("kind", ["turned", "soft mask"])
def test_a_jpeg_2000_without_all_its_tiles_is_found(kind: str) -> None:
    """The end sign is there. PDFium draws the place of the tile white, and says nothing."""

    def page(data: bytes) -> bytes:
        # White is black when it is turned. In a soft mask it shows the black picture.
        return alone(jpx(data, TURNED)) if kind == "turned" else as_mask(jpx(data, ""), "SMask")

    def jpx(data: bytes, words: str) -> bytes:
        return picture(data, f"/Filter /JPXDecode {words}")

    places = [at for at in range(len(TILES)) if TILES[at : at + 4] == b"\xff\x90\0\x0a"]
    assert len(places) == 4
    last = TILES[: places[3]] + TILES[-2:]
    assert is_shown(page(TILES))
    assert dark(page(last)) != dark(page(TILES))
    assert not is_shown(page(last))
    assert not is_shown(page(TILES[:-2]))
    for hostile in (TILES[: places[0]], TILES[: places[1] + 8], TILES[: places[0] + 6] + bytes(99)):
        with pytest.raises(Broken):
            load_sheet._size_of_jpx(hostile)


@pytest.mark.covers("FR-22")
def test_a_tile_of_a_jpeg_2000_has_as_many_parts_as_it_says() -> None:
    at = TILES.index(b"\xff\x90\0\x0a") + 11
    assert TILES[at] == 1

    def page(data: bytes) -> bytes:
        return alone(picture(data, "/Filter /JPXDecode"))

    assert is_shown(page(TILES))
    assert not is_shown(page(TILES[:at] + b"\2" + TILES[at + 1 :]))


@pytest.mark.covers("FR-22")
def test_a_jpeg_2000_that_only_pdfium_finds_broken_is_found() -> None:
    """All tiles are there, but not the words for how they are packed."""
    at = TILES.index(b"\xff\x52")
    size = int.from_bytes(TILES[at + 2 : at + 4])
    data = TILES[:at] + TILES[at + 2 + size :]
    assert load_sheet._size_of_jpx(data) == (SIDE, SIDE)
    content = alone(picture(data, f"/Filter /JPXDecode {TURNED}"))
    assert dark(content) == 0 < dark(alone(picture(TILES, f"/Filter /JPXDecode {TURNED}")))
    assert not is_shown(content)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("good", "old", "new"),
    [
        (picture(FAX, FAX_WORDS, 1), b"/BitsPerComponent 1", b"/BitsPerComponent 8"),
        (picture(FAX, FAX_WORDS, 1), b"/Rows 400", b"/Rows 200"),
        (scan("DCTDecode", SCANS["DCTDecode"]), b"/BitsPerComponent 8", b"/BitsPerComponent 1"),
        (scan("DCTDecode", SCANS["DCTDecode"]), b"/Width", b"/Decode [0 1 0 1 0 1] /Width"),
        (scan("DCTDecode", SCANS["DCTDecode"]), b"/Width", b"/Decode [0] /Width"),
    ],
)
def test_the_words_of_a_picture_agree(good: bytes, old: bytes, new: bytes) -> None:
    assert old in good
    assert is_shown(alone(good))
    assert not is_shown(alone(good.replace(old, new, 1)))


@pytest.mark.covers("FR-22")
def test_a_font_whose_name_is_a_text_brings_its_file() -> None:
    """Nobody can say if it is only a part of a font."""
    plain = SIMPLE.replace("/Widths", "/Encoding /WinAnsiEncoding /Widths")
    with_file = written(plain, PACKED).replace(
        b"/BaseFont /AAAAAA+TEST", b"/BaseFont (AAAAAA+TEST)"
    )
    without = written(plain, names="").replace(b"/BaseFont /AAAAAA+TEST", b"/BaseFont (TEST)")
    assert is_shown(with_file)
    assert not is_shown(without)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("name", ["RunLengthDecode", "LZWDecode", "none"])
def test_a_picture_with_more_rows_than_the_pdf_says_is_found(name: str) -> None:
    def page(data: bytes) -> bytes:
        filters = "" if name == "none" else f"/Filter /{name}"
        pack = {"RunLengthDecode": run_length, "LZWDecode": lzw}.get(name, bytes)
        return alone(picture(pack(data), filters))

    assert is_shown(page(PIXELS))
    assert is_shown(page(PIXELS + b"\n"))  # some programs write it behind the last row
    assert not is_shown(page(PIXELS + bytes(SIDE)))


def run_length(data: bytes) -> bytes:
    parts = [data[at : at + 128] for at in range(0, len(data), 128)]
    return b"".join(bytes([len(one) - 1]) + one for one in parts) + b"\x80"


@pytest.mark.covers("FR-22")
def test_a_jpeg_2000_or_jpeg_needs_as_many_colours_as_the_pdf_says() -> None:
    red = saved(Image.new("RGB", (SIDE, SIDE), "red"), "JPEG")
    assert is_shown(alone(picture(red, "/Filter /DCTDecode", space="/DeviceRGB")))
    assert not is_shown(alone(picture(red, "/Filter /DCTDecode")))


@pytest.mark.covers("FR-22")
def test_a_jpeg_with_other_bytes_before_it_is_shown() -> None:
    assert is_shown(alone(scan("DCTDecode", b"\r\n\0" + SCANS["DCTDecode"])))
    assert not is_shown(alone(scan("DCTDecode", b"\r\n\0")))
    # The text form has no end, but the JPEG has one.
    text_form = scan("DCTDecode", SCANS["DCTDecode"].hex().encode())
    assert is_shown(alone(text_form.replace(b"/DCTDecode", b"[/ASCIIHexDecode /DCTDecode]")))


@pytest.mark.covers("NFR-24")
def test_a_false_head_in_a_jpeg_2000_does_not_hide_its_size(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    data = SCANS["JPXDecode"]
    false = b"\xff\x4f\xff\x51" + bytes(4) + struct.pack(">IIII", 1, 1, 0, 0)
    at = 12 + int.from_bytes(data[12:16])  # behind the two boxes that must be the first
    boxed = data[:at] + struct.pack(">I4s", len(false) + 8, b"free") + false + data[at:]
    assert load_sheet._size_of_jpx(data) == load_sheet._size_of_jpx(boxed) == (SIDE, SIDE)
    assert is_shown(alone(scan("JPXDecode", boxed)))
    alone_in_file = data[data.index(false[:4]) :]
    assert load_sheet._size_of_jpx(alone_in_file) == (SIDE, SIDE)
    for hostile in (b"", b"TEST", bytes(99), struct.pack(">I4s", 8, b"free") * 2_000 + data):
        with pytest.raises(Broken):
            load_sheet._size_of_jpx(hostile)


# --- The test page


def test_a_part_that_makes_no_object_on_the_test_page_is_lost() -> None:
    def look(kind: str) -> None:
        file = io.BytesIO()
        PdfDocument(written(kind, PACKED)).save(file)
        load_sheet.check(PdfCopy(file.getvalue()), [Ref(6)], {b"3 0 R": False})

    look(COMPOSED)
    with pytest.raises(Broken):
        look(COMPOSED.replace("13 0 R", ""))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("fonts", [(b"3 0 R", b"14 0 R"), (b"14 0 R", b"3 0 R")])
def test_a_good_font_does_not_hide_one_that_pdfium_cannot_load(fonts: tuple[bytes, ...]) -> None:
    lost = COMPOSED.replace("13 0 R", "null")
    others = {14: f"<< /Type /Font /BaseFont /AAAAAA+TEST {lost} >>".encode()}
    file = io.BytesIO()
    used = written(COMPOSED, PACKED, others=others).replace(b"/F 3 0 R", b"/F 3 0 R /G 14 0 R", 1)
    PdfDocument(used).save(file)
    copy = PdfCopy(file.getvalue())

    load_sheet.check(copy, [], {b"3 0 R": True})
    with pytest.raises(Broken):
        load_sheet.check(copy, [], dict.fromkeys(fonts, True))


@pytest.mark.covers("NFR-24")
def test_a_bomb_in_a_picture_or_a_font_ends_in_time() -> None:
    packer = zlib.compressobj(9)
    data = b"".join(packer.compress(bytes(10_000_000)) for _ in range(200)) + packer.flush()

    begin = time.monotonic()
    assert not is_shown(alone(picture(data, DEFLATE)))  # it has more rows
    assert not is_shown(written(SIMPLE, data))
    seconds = time.monotonic() - begin
    MEASURED.append(f"a picture and a font of 2 GB, packed: {seconds:.1f} s")
    assert seconds < 20


@pytest.mark.covers("NFR-24")
def test_40_made_pages_end_in_time(monkeypatch: pytest.MonkeyPatch) -> None:
    """As many pages as one job has: the eight pages of the made files, five times. All are good."""
    whole = PdfDocument.new()
    for _ in range(5):
        for name in ("TEST-letter", "TEST-letter-scan", "TEST-several-papers"):
            whole.import_pages(PdfDocument(MADE / f"{name}.pdf"))
    file = io.BytesIO()
    whole.save(file)
    document = PdfDocument(file.getvalue())
    assert len(document) == 40
    pages, sheets = [], []
    look = load_sheet.check

    def timed(*words: Any) -> set[Ref]:
        begin = time.monotonic()
        broken = look(*words)
        sheets.append(time.monotonic() - begin)
        return broken

    monkeypatch.setattr(load_sheet, "check", timed)
    for page in range(40):
        begin = time.monotonic()
        assert not lost_parts.check(document, page)
        pages.append(time.monotonic() - begin)
    MEASURED.append(
        f"40 made pages: {sum(pages):.2f} s, the slowest {max(pages):.3f} s;"
        f" of this the test page {sum(sheets):.2f} s, the slowest {max(sheets):.3f} s"
    )
    assert sum(pages) < 30
