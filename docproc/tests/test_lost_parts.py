"""T-DOC-18: a page that would miss a part of the paper has no picture, and a good page has one."""

import base64
import contextlib
import io
import struct
import time
import tracemalloc
import zlib
from pathlib import Path
from typing import Any

import pytest
from PIL import Image
from pypdfium2 import PdfDocument

from docproc import image_worker, jbig2, load_sheet, lost_parts, pdf_copy
from docproc.page_image import make_page_image
from docproc.pdf_copy import Broken, PdfCopy, Ref, plain, read, written
from tests.pdfs import WIDTH, file, form, pages, pdf, stream, text
from tests.samples import MEASURED
from tests.test_page_image import LIMITS, SCAN, SCANS, saved, scan

SIDE = 400
WORDS = text(50, 700, "TEST " * 12)
FULL_PAGE = b"0 0 595 842 re f"
INNER = "/Resources << /XObject << /X10 10 0 R >> >>"


def is_shown(content: bytes, page: int = 0) -> bool:
    try:
        lost_parts.check(PdfDocument(content), page)
    except Broken:
        return False
    return True


def dark(content: bytes, page: int = 0) -> int:
    """How many dark pixels PDFium draws. It shows what a person would see without our look."""
    picture = PdfDocument(content)[page].render(scale=0.5).to_pil().convert("L")
    return sum(picture.histogram()[:128])


# --- JBIG2: PDFium says nothing when it breaks


def fax() -> bytes:
    """Stripes, packed like a fax. One part of JBIG2 can hold this form."""
    rows = bytes((x * 7 + y) % 251 for y in range(SIDE) for x in range(SIDE // 8))
    tiff = saved(Image.frombytes("1", (SIDE, SIDE), rows), "TIFF", compression="group4")
    with Image.open(io.BytesIO(tiff)) as one:
        tags: Any = vars(one)["tag_v2"]
        return tiff[tags[273][0] :][: tags[279][0]]


def part(number: int, kind: int, data: bytes, needs: bytes = b"") -> bytes:
    """ "needs" has the numbers of the parts that this one uses."""
    head = struct.pack(">IBB", number, kind, len(needs) << 5) + needs
    return head + struct.pack(">BI", 1, len(data)) + data


AREA = (SIDE, SIDE)
SIZE = struct.pack(">II", *AREA) + bytes(8)
HEAD = part(0, 48, SIZE + bytes(3))
PIXELS = part(1, 38, SIZE + b"\0\1" + fax())
END = part(2, 49, b"")
LETTERS = part(1, 6, SIZE + bytes(30))  # without the part that has their shapes
WHOLE = HEAD + PIXELS + END


def jbig2_scan(data: bytes, more: str = "") -> bytes:
    return scan("JBIG2Decode " + more, data).replace(b"Component 8", b"Component 1")


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "data",
    [
        WHOLE,
        HEAD + PIXELS,
        HEAD + PIXELS + b"\r\n",
        WHOLE + part(3, 51, b""),
        HEAD + PIXELS + bytes(4),
        HEAD + END,  # the empty back of a sheet
    ],
)
def test_a_whole_jbig2_scan_is_shown(tmp_path: Path, data: bytes) -> None:
    path = tmp_path / "1"
    path.write_bytes(pdf(SCAN, "", {10: jbig2_scan(data)}, (10,)))

    assert make_page_image(path, 1, None, LIMITS)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "data",
    [
        b"",
        WHOLE[:1],
        WHOLE[:15],
        HEAD,  # perhaps an empty page, perhaps cut. Nobody can say it
        PIXELS + END,
        HEAD + PIXELS + part(3, 48, SIZE + bytes(3)),  # a second page, and only this one shows
        HEAD + LETTERS + END,
        HEAD + part(1, 6, SIZE + bytes(30), b"\x09") + END,
        HEAD + PIXELS[:15],
        HEAD + PIXELS[: len(PIXELS) // 2],
        HEAD + PIXELS[:-1],
        b"TEST" * 9,
        HEAD + END + PIXELS,  # behind the end PDFium draws nothing
        HEAD + part(3, 51, b"") + PIXELS,
        HEAD + END + b"TEST" * 9,
    ],
)
def test_a_jbig2_scan_that_breaks_is_not_a_white_page(tmp_path: Path, data: bytes) -> None:
    path = tmp_path / "1"
    path.write_bytes(pdf(SCAN, "", {10: jbig2_scan(data)}, (10,)))

    assert make_page_image(path, 1, None, LIMITS) is None


@pytest.mark.covers("FR-22")
def test_the_shared_part_of_a_jbig2_scan_is_checked_too() -> None:
    def page(shared: bytes | None) -> bytes:
        picture = jbig2_scan(WHOLE, "/DecodeParms << /JBIG2Globals 11 0 R >>")
        return pdf(SCAN, "", {10: picture} | ({} if shared is None else {11: shared}), (10,))

    good = part(9, 62, b"TEST")  # a remark, which draws nothing
    assert is_shown(page(stream(good)))
    assert not is_shown(page(stream(good[:-1])))
    assert not is_shown(page(None))


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize(
    "data",
    [
        PIXELS[:7] + b"\xff\xff\xff\xff" + PIXELS[11:],  # no length
        PIXELS[:7] + b"\x7f\xff\xff\xff" + PIXELS[11:],  # far behind the end
        PIXELS[:5] + b"\xff\xff\xff\xff" + PIXELS[9:],  # half a billion parts before it
        part(1, 0, b"") * (jbig2._MAX_PARTS + 1) + PIXELS,
        *(PIXELS[:size] for size in range(12)),
    ],
)
def test_hostile_lengths_of_jbig2_end_the_look(data: bytes) -> None:
    with pytest.raises(Broken):
        jbig2.check(HEAD + data, AREA)


@pytest.mark.covers("FR-22")
def test_letters_of_jbig2_need_their_shapes() -> None:
    shapes, letters = part(1, 0, b"TEST"), part(2, 6, b"TEST", b"\1")
    jbig2.check(HEAD + shapes + letters, AREA)
    jbig2.check(HEAD + letters, AREA, shapes)
    other, needs_9 = part(1, 53, b"TEST"), part(2, 42, b"TEST", b"\x09")
    for data in (HEAD + letters, HEAD + other + letters, HEAD + needs_9):
        with pytest.raises(Broken):
            jbig2.check(data, AREA)


def test_a_part_of_jbig2_without_content_is_no_fault() -> None:
    jbig2.check(HEAD + part(1, 0, b"") * 1_000 + PIXELS, AREA)


# --- Pictures at each place

PATTERN = f"/Type /Pattern /PatternType 1 /PaintType 1 /TilingType 1 /BBox [0 0 595 842] /XStep 595 /YStep 842 {INNER}"
GROUP = f"/Type /XObject /Subtype /Form /BBox [0 0 595 842] /Group << /S /Transparency /CS /DeviceGray >> {INNER}"
LETTER = (
    "<< /Type /Font /Subtype /Type3 /FontBBox [0 0 1000 1000] /FontMatrix [0.001 0 0 0.001 0 0]"
    " /FirstChar 65 /LastChar 65 /Widths [1000] /CharProcs << /A 13 0 R >>"
    f" /Encoding << /Type /Encoding /Differences [65 /A] >> {INNER} >>"
).encode()
FILL = b"/Pattern cs /P1 scn 0 0 595 842 re f"
PLACES: dict[str, tuple[bytes, str, dict[int, bytes]]] = {
    "page": (b"/X10 Do", "", {}),
    "name in another spelling": (b"/X#310 Do", "", {}),
    "form in a form": (b"/X11 Do", "", {11: form(b"/X12 Do", 12), 12: form(SCAN, 10)}),
    "pattern": (FILL, "/Pattern << /P1 13 0 R >>", {13: stream(SCAN, PATTERN)}),
    "mask of a drawing": (
        b"/G1 gs 0 0 595 842 re f",
        "/ExtGState << /G1 << /SMask << /S /Luminosity /G 13 0 R >> >> >>",
        {13: stream(SCAN, GROUP)},
    ),
    "letter": (
        b"BT /T1 500 Tf 50 50 Td (A) Tj ET",
        "/Font << /T1 12 0 R >>",
        {12: LETTER, 13: stream(b"1000 0 d0 1000 0 0 1000 0 0 cm /X10 Do")},
    ),
    "outside of the page": (b"q 9 0 0 9 9000 9000 cm /X10 Do Q", "", {}),
    "without a size": (b"q 0 0 0 0 0 0 cm /X10 Do Q", "", {}),
}


def page_with(place: str, picture: dict[int, bytes]) -> bytes:
    draw, resources, objects = PLACES[place]
    content = pdf(draw, "", objects | picture, (10, 11))
    return content.replace(b" /XObject << /X6", f" {resources} /XObject << /X6".encode(), 1)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("place", PLACES)
def test_a_lost_picture_is_found_at_each_place(place: str) -> None:
    """Also outside of what the page shows: nobody can say what the program that made it wanted."""
    assert is_shown(page_with(place, {10: scan("DCTDecode", SCANS["DCTDecode"])}))
    assert not is_shown(page_with(place, {10: scan("DCTDecode", b"TEST")}))
    cut = scan("RunLengthDecode", SCANS["RunLengthDecode"][:1_000])
    assert not is_shown(page_with(place, {10: cut}))  # only PDFium sees it
    assert not is_shown(page_with(place, {}))  # the file does not have it


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("kind", ["SMask", "Mask"])
def test_a_lost_mask_is_found(kind: str) -> None:
    """Scanners keep the letters there. The picture itself is good, and the page would be white."""

    def page(mask: dict[int, bytes]) -> bytes:
        picture = scan(f"FlateDecode /{kind} 11 0 R", SCANS["FlateDecode"])
        return pdf(SCAN, "", {10: picture} | mask, (10,))

    assert is_shown(page({11: jbig2_scan(WHOLE)}))
    assert not is_shown(page({11: jbig2_scan(WHOLE[:-30])}))
    assert not is_shown(page({}))
    assert is_shown(page({11: b"[0 1]"})) == (kind == "Mask")  # a list of colours


@pytest.mark.covers("FR-22")
def test_a_picture_in_the_content_is_found() -> None:
    """Without a size. PDFium leaves out most of the other broken ones, and nobody sees it."""

    def page(size: bytes) -> bytes:
        head = b"BI " + size + b" /BPC 8 /CS /G /F /DCT ID "
        return pdf(b"400 0 0 400 0 0 cm " + head + SCANS["DCTDecode"] + b"\nEI")

    assert is_shown(page(b"/W 400 /H 400"))
    assert not is_shown(page(b""))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("state", "look", "good"),
    [
        ("/On", "11 0 R", True),
        ("/On", "12 0 R", False),  # its picture is lost
        ("/On", "20 0 R", False),  # the file does not have it
        ("/Off", "20 0 R", True),  # it does not show
        ("/On", "/Off", False),  # a name or null is no look, so the tick is lost
        ("/On", "null", False),
        ("/Off", "null", True),
    ],
)
def test_only_the_look_that_a_check_box_shows_counts(state: str, look: str, good: bool) -> None:
    note = f"<< /Type /Annot /Subtype /Widget /FT /Btn /Rect [50 50 90 90] /AS {state} /AP << /N << /On {look} >> >> >>"
    objects = {11: form(WORDS, 10), 12: form(SCAN, 10), 13: note.encode()}

    assert is_shown(pdf(WORDS, "/Annots [13 0 R]", objects)) == good


def noted(note: str, page: str = "/Annots [13 0 R]", root: str = "") -> bytes:
    objects = {
        1: f"<< /Type /Catalog /Pages 2 0 R {root} >>".encode(),
        11: form(b"0 0 300 300 re f", 6),
        13: f"<< /Type /Annot /Rect [50 50 390 390] /F 4 {note} >>".encode(),
        14: b"<< /FT /Tx /V (TEST) /Kids [13 0 R] >>",
        15: b"<< /Parent 14 0 R >>",
        16: b"<< /Parent 16 0 R >>",
        17: stream(b"TEST"),
        18: b"<< /FT /Btn /V /Yes >>",
    }
    return pdf(b"", page, objects)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "note",
    [
        "/Subtype /Stamp /AP 20 0 R",
        "/Subtype /Stamp /AP << /N 20 0 R >>",
        "/Subtype /Link /AP 20 0 R",  # a link needs no look, but this one had one
        "/Subtype /Link /AP << /N 20 0 R >>",
        "/Subtype /Stamp",
        "/Subtype /Line /L [50 50 390 390]",
        "/Subtype /Widget /FT /Tx /V (TEST)",
        "/Subtype /Widget /Parent 14 0 R",
        "/Subtype /Widget /Parent 15 0 R",  # two lists above it
        "/Subtype /Widget /Parent 16 0 R",  # a list that is above itself
        "/Subtype /Widget /FT /Ch /V [(TESTA) (TESTB)]",
        "/Subtype /Widget /FT /Tx /V 17 0 R",  # a long text
        "/Subtype /Widget /FT /Tx /V 20 0 R",
        # The look for this state is not there, so the tick is lost.
        "/Subtype /Widget /FT /Btn /AS /Yes",
        "/Subtype /Widget /FT /Btn /V /Yes /AS /Yes /AP << /N << /Off 11 0 R >> >>",
        "/Subtype /Widget /FT /Btn /V /Yes /AS /Yes /AP << /N << /1 11 0 R >> >>",
        "/Subtype /Widget /FT /Btn /V /Yes /AS /Yes /AP << /N << /Off 11 0 R /Yes null >> >>",
        "/Subtype /Widget /FT /Btn /V /Yes /AP << /N << /1 11 0 R >> >>",
        "/Subtype /Widget /FT /Btn /V (Yes) /AP << /N << /1 11 0 R >> >>",
        "/Subtype /Widget /Parent 18 0 R /AP << /N << /1 11 0 R >> >>",
    ],
)
def test_a_note_that_pdfium_does_not_draw_is_found(note: str) -> None:
    content = noted(note)
    assert dark(content) == 0
    assert not is_shown(content)


FONTS = "/DR << /Font << /F 3 0 R >> >>"
TYPED = "/Subtype /FreeText /DA (/F 20 Tf 0 g)"


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("words", "root"),
    [
        ("/Subtype /FreeText", f"/AcroForm << /Fields [] {FONTS} >>"),  # no /DA
        (TYPED, "/AcroForm << /Fields [] /DA (/F 20 Tf 0 g) >>"),  # no fonts
        (f"{TYPED} /AP << /N << >> >>", ""),
    ],
)
def test_a_typed_text_without_a_look_is_found(words: str, root: str) -> None:
    """People type on a form like this. PDFium draws it in one file, and nothing in the next one."""
    content = noted(f"{words} /Contents (CHF 0.01)", root=root)
    assert dark(content) == 0
    assert not is_shown(content)
    assert is_shown(noted(words, root=root))  # there is no text
    assert is_shown(noted("/Subtype /FreeText /Contents (CHF 0.01) /AP << /N 11 0 R >>", root=root))


@pytest.mark.covers("FR-22")
def test_letters_that_are_missing_in_a_look_of_pdfium_are_found(tmp_path: Path) -> None:
    """With other letters it draws only the frame. A made look counts as none, with and without a form."""
    path = tmp_path / "1"
    for root in ("", f"/AcroForm << /Fields [] {FONTS} >>"):
        content = noted(f"{TYPED} /Contents <FEFF04220415042104220022>", root=root)
        assert dark(content) < dark(noted(f"{TYPED} /Contents (TEST TEST)", root=root))
        assert not is_shown(content)
        path.write_bytes(content)
        assert make_page_image(path, 1, None, LIMITS) is None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("page", ["/Annots [20 0 R]", "/Annots 20 0 R"])
def test_a_note_that_the_file_does_not_have_is_found(page: str) -> None:
    assert not is_shown(noted("/Subtype /Link", page))


@pytest.mark.parametrize(
    "note",
    [
        "/Subtype /Link",
        "/Subtype /Stamp /F 2",  # hidden
        "/Subtype /Stamp /F 32",
        "/Subtype /Widget /FT /Tx",
        "/Subtype /Widget /FT /Tx /V ()",
        "/Subtype /Widget /FT /Btn /V /Off",
        "/Subtype /Widget /FT /Ch /V []",
        "/Subtype /Widget /FT /Btn /AS /Off /AP << /N << /Yes 11 0 R >> >>",
        "/Subtype /Widget /FT /Btn /AP << /N << /Yes 20 0 R >> >>",  # it is not ticked
        "/Subtype /Widget /FT /Btn /T (TEST) /V /Yes /AS /Yes /AP << /N << /Yes 11 0 R >> >>",
        "/Subtype /Widget /FT /Sig /V << /Type /Sig >>",  # a signature that nobody should see
        "/Subtype /Highlight /QuadPoints [50 390 390 390 50 50 390 50] /C [1 0 0]",
    ],
)
def test_a_note_that_has_nothing_to_show_is_no_fault(note: str) -> None:
    assert is_shown(noted(note))


def test_a_field_of_the_form_gets_its_look_from_pdfium(tmp_path: Path) -> None:
    words = "/FT /Tx /T (TEST) /V (TEST) /DA (/F 90 Tf 0 g)"
    field = f"<< /Type /Annot /Subtype /Widget /Rect [50 50 390 390] /F 4 {words} >>"
    form = "/AcroForm << /Fields [13 0 R] /DR << /Font << /F 3 0 R >> >> >>"
    root = f"<< /Type /Catalog /Pages 2 0 R {form} >>"
    path = tmp_path / "1"
    path.write_bytes(pdf(b"", "/Annots [13 0 R]", {1: root.encode(), 13: field.encode()}))

    assert make_page_image(path, 1, None, LIMITS)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("own", "there", "good"),
    [
        ("", True, True),
        ("/Font << >>", True, True),  # then PDFium takes the list of the page
        ("/Pattern << >>", True, False),
        ("", False, False),
    ],
)
def test_a_pattern_is_found_in_the_list_that_pdfium_takes(
    own: str, there: bool, good: bool
) -> None:
    words = f"/Type /XObject /Subtype /Form /BBox [0 0 595 842] /Resources << {own} >>"
    objects = {11: stream(FILL, words)}
    if there:
        objects[13] = stream(b"0 0 595 842 re f", PATTERN)
    content = pdf(b"/X11 Do", "", objects, (11,))
    content = content.replace(b" /XObject << /X6", b" /Pattern << /P1 13 0 R >> /XObject << /X6", 1)

    assert (dark(content) > 0) == good
    assert is_shown(content) == good


def test_a_page_can_have_its_names_from_the_list_above() -> None:
    """The page of the made file has its own. Here the list of the pages has them."""

    def page(there: bool) -> bytes:
        above = b"<< /Type /Pages /Count 1 /Kids [7 0 R] /MediaBox [0 0 595 842] /Resources << /XObject << /X10 10 0 R >> >> >>"
        own = b"<< /Type /Page /Parent 2 0 R /Contents 8 0 R >>"
        picture = {10: scan("DCTDecode", SCANS["DCTDecode"])} if there else {}
        return pdf(SCAN, "", {2: above, 7: own} | picture)

    assert is_shown(page(True))
    assert not is_shown(page(False))


SIZE_OF_PAGE = "/MediaBox [0 0 595 842]"
PICTURE = "/Resources << /XObject << /X10 10 0 R >> >>"


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("page", "white", "good"),
    [
        ("/Parent 2 0 R", False, True),
        (f"/Parent 20 0 R {SIZE_OF_PAGE} {PICTURE}", False, False),  # it leads nowhere
        (SIZE_OF_PAGE, True, False),
        (f"/Parent 20 0 R {SIZE_OF_PAGE}", True, False),
        (f"/Parent 12 0 R {SIZE_OF_PAGE}", True, False),
        ("/Parent 13 0 R", True, False),
        (PICTURE, False, False),  # without its size. PDFium takes another one
        (f"/Parent 14 0 R {SIZE_OF_PAGE} {PICTURE}", False, False),  # a list above itself
    ],
)
def test_pdfium_goes_up_from_the_page_and_not_down_to_it(
    page: str, white: bool, good: bool
) -> None:
    """The list of the pages has a good picture. PDFium asks the list that the page names."""
    other = "/Resources << /XObject << /X10 6 0 R >> >>"
    objects = {
        2: f"<< /Type /Pages /Count 1 /Kids [7 0 R] {SIZE_OF_PAGE} {PICTURE} >>",
        7: f"<< /Type /Page /Contents 8 0 R {page} >>",
        12: "<< /Type /Pages >>",
        13: f"<< /Type /Pages {SIZE_OF_PAGE} {other} >>",
        14: "<< /Type /Pages /Parent 14 0 R >>",
    }
    picture = {10: scan("DCTDecode", SCANS["DCTDecode"]), 6: scan("DCTDecode", white_jpeg())}
    content = pdf(SCAN, "", {at: one.encode() for at, one in objects.items()} | picture)

    assert (dark(content) == 0) == white
    assert is_shown(content) == good


def white_jpeg() -> bytes:
    return saved(Image.new("L", (SIDE, SIDE), 255), "JPEG")


@pytest.mark.covers("FR-22")
def test_a_page_without_a_size_is_cut_by_pdfium() -> None:
    """PDFium takes US Letter. The first line of an A4 page is then outside."""

    def page(size: str) -> bytes:
        pages = f"<< /Type /Pages /Count 1 /Kids [7 0 R] {size} >>"
        return pdf(text(50, 815, "TEST"), "", {2: pages.encode()})

    assert dark(page(SIZE_OF_PAGE)) > dark(page("")) == 0
    assert is_shown(page(SIZE_OF_PAGE))
    assert not is_shown(page(""))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("empty", ["20 0 R", "null", "12 0 R", "<< >>"])
def test_an_empty_place_in_the_list_of_pages_is_a_page_for_pdfium(empty: str) -> None:
    """Then it draws another page than the one that our code looks at."""
    page = "<< /Type /Page /Parent 2 0 R /Contents 8 0 R /Resources << /XObject << /X10 %d 0 R >> >> >>"

    def file(kids: str) -> bytes:
        pages = f"<< /Type /Pages /Count 2 /Kids [{kids}] {SIZE_OF_PAGE} >>"
        objects = {2: pages, 7: page % 11, 9: page % 10, 12: "null"}
        pictures = {
            10: scan("DCTDecode", SCANS["DCTDecode"]),
            11: scan("DCTDecode", b"TEST"),
        }
        return pdf(SCAN, "", {at: one.encode() for at, one in objects.items()} | pictures)

    good, bad = file("7 0 R 9 0 R"), file(f"{empty} 7 0 R 9 0 R")
    assert dark(good, 1) > dark(bad, 1) == 0
    assert is_shown(good, 1)
    assert not is_shown(bad, 1)


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize(("deep", "good"), [(40, True), (41, False)])
def test_forms_that_pdfium_does_not_reach_are_found(deep: int, good: bool) -> None:
    last = 9 + deep
    forms = {at: form(b"/X%d Do" % (at + 1), at + 1) for at in range(10, last)}
    content = pdf(b"/X10 Do", "", forms | {last: form(b"0 0 300 300 re f", 6)}, (10,))

    assert (dark(content) > 0) == good
    assert is_shown(content) == good


def bare(content: bytes, words: str = "") -> bytes:
    """A form. Without "words" it has no list of its own, so its names are in the list of its parent."""
    return stream(content, f"/Type /XObject /Subtype /Form /BBox [-9999 -9999 9999 9999] {words}")


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("draw", [b"/X11 Do /X12 Do", b"/X12 Do /X11 Do"])
@pytest.mark.parametrize(
    ("other", "good"),
    [("/X10 10 0 R", True), ("/X10 13 0 R", False), ("/X10 20 0 R", False), ("", False)],
)
def test_a_form_without_a_list_is_looked_at_for_each_parent(
    draw: bytes, other: str, good: bool
) -> None:
    """The page draws it with its own picture, and another form with another one."""
    objects = {
        10: scan("DCTDecode", SCANS["DCTDecode"]),
        11: bare(b"q 200 0 0 200 50 500 cm /X10 Do Q"),
        12: bare(
            b"1 0 0 1 0 -400 cm /X11 Do", f"/Resources << /XObject << /X11 11 0 R {other} >> >>"
        ),
        13: scan("DCTDecode", b"TEST"),
    }
    content = pdf(draw, "", objects, (10, 11, 12))
    one = dark(pdf(b"/X11 Do", "", objects, (10, 11)))

    assert (dark(content) > 1.5 * one) == good
    assert is_shown(content) == good


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("old", "new"),
    [
        ("/PatternType 1", "/PatternType 20 0 R"),
        ("/BBox [0 0 595 842]", ""),
        ("/BBox [0 0 595 842]", "/BBox 20 0 R"),
        ("/XStep 595", ""),
        ("/XStep 595", "/XStep 0"),
        ("/YStep 842", "/YStep -0.0"),
        ("/YStep 842", "/YStep 20 0 R"),
    ],
)
def test_a_pattern_that_pdfium_cannot_repeat_is_found(old: str, new: str) -> None:
    def page(words: str) -> bytes:
        objects = {10: scan("DCTDecode", SCANS["DCTDecode"]), 13: stream(SCAN, words)}
        return pdf(FILL, "/Resources << /Pattern << /P1 13 0 R >> >>", objects)

    assert dark(page(PATTERN)) > dark(page(PATTERN.replace(old, new))) == 0
    assert is_shown(page(PATTERN))
    assert not is_shown(page(PATTERN.replace(old, new)))
    assert not is_shown(page(PATTERN.replace("/PaintType 1", "")))  # white only in some sizes


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("draw", [b"/Pattern cs /P1 scn 0 0 595 842 re f", b"/S1 sh"])
@pytest.mark.parametrize("there", [True, False])
def test_colours_that_run_into_each_other_need_their_function(draw: bytes, there: bool) -> None:
    names = "/Pattern << /P1 13 0 R >> /Shading << /S1 14 0 R >>"
    words = "/ShadingType 2 /ColorSpace /DeviceGray /Coords [0 0 595 0] /Function 15 0 R"
    objects = {
        13: b"<< /Type /Pattern /PatternType 2 /Shading 14 0 R >>",
        14: f"<< {words} >>".encode(),
    }
    if there:
        objects[15] = b"<< /FunctionType 2 /Domain [0 1] /C0 [0] /C1 [0.4] /N 1 >>"
    content = pdf(draw, f"/Resources << {names} >>", objects)

    assert (dark(content) > 0) == there
    assert is_shown(content) == there


@pytest.mark.covers("FR-22")
def test_a_colour_space_of_the_page_needs_its_function() -> None:
    space = "/Resources << /ColorSpace << /C1 [/Separation /TEST /DeviceGray 13 0 R] >> >>"
    function = b"<< /FunctionType 2 /Domain [0 1] /C0 [1] /C1 [0] /N 1 >>"
    draw = b"/C1 cs 1 scn 0 0 300 300 re f"

    assert is_shown(pdf(draw, space, {13: function}))
    assert not is_shown(pdf(draw, space))


CHANGED = "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding 21 0 R >>"
SIGNS = text(50, 500, "1234", size=90)
GOOD_LETTERS = b"/Encoding << /Differences [65 /a /b] >> /CharProcs << /a 13 0 R /b 13 0 R >>"


OTHER_SIGNS = {
    20: CHANGED.encode(),
    21: b"<< /Type /Encoding /Differences [49 /seven /eight] >>",
    22: b"<< /Font << /F 20 0 R >> >>",
    24: b"null",
}


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("names", "good"), [("22 0 R", True), ("23 0 R", False), ("24 0 R", False)]
)
@pytest.mark.parametrize("place", ["form", "look"])
def test_a_part_whose_own_list_of_names_is_lost_is_found(
    place: str, names: str, good: bool
) -> None:
    """PDFium takes the list of the page. The same name is another font there: "1234" for "7834"."""

    def page(names: str) -> bytes:
        words = f"/Type /XObject /Subtype /Form /BBox [0 0 595 842] /Resources {names}"
        note = b"<< /Type /Annot /Subtype /Stamp /Rect [0 0 595 842] /AP << /N 10 0 R >> >>"
        objects = OTHER_SIGNS | {10: stream(SIGNS, words), 14: note}
        if place == "form":
            return pdf(b"/X10 Do", "", objects, (10,))
        return pdf(b"", "/Annots [14 0 R]", objects)

    assert dark(page("22 0 R")) > 0
    assert (dark(page(names)) == dark(page("22 0 R"))) == good
    assert is_shown(page(names)) == good


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("names", "good"), [("22 0 R", True), ("23 0 R", False), ("24 0 R", False)]
)
def test_a_drawn_letter_whose_own_list_is_lost_is_found(names: str, good: bool) -> None:
    """The page has a white picture with the same name."""
    objects = {
        6: scan("DCTDecode", white_jpeg()),
        10: scan("DCTDecode", SCANS["DCTDecode"]),
        12: LETTER.replace(INNER.encode(), f"/Resources {names}".encode()),
        13: stream(b"1000 0 d0 1000 0 0 1000 0 0 cm /X10 Do"),
        22: b"<< /XObject << /X10 10 0 R >> >>",
        24: b"null",
    }
    page = "/Resources << /Font << /T1 12 0 R >> /XObject << /X10 6 0 R >> >>"
    content = pdf(b"BT /T1 500 Tf 50 50 Td (A) Tj ET", page, objects)

    assert (dark(content) > 0) == good
    assert is_shown(content) == good


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(("font", "good"), [("20 0 R", True), ("24 0 R", False), ("null", False)])
def test_a_font_that_is_null_is_found(font: str, good: bool) -> None:
    """PDFium takes Helvetica, and draws "1234" in place of "7834"."""
    content = pdf(SIGNS, f"/Resources << /Font << /F {font} >> >>", OTHER_SIGNS)
    right = pdf(SIGNS, "/Resources << /Font << /F 20 0 R >> >>", OTHER_SIGNS)

    assert (dark(content) == dark(right)) == good
    assert is_shown(content) == good


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("words", "good"),
    [
        ("/BBox [0 0 99 99]", True),
        ("/BBox [99 99 0 0]", True),
        ("/BBox [0 0 99 99] /Matrix [1 0 0 1 9 9]", True),
        ("/BBox [0 0 0 0]", False),
        ("/BBox [0 0 99 0]", False),
        ("/BBox [0 0 99]", False),
        ("/BBox [0 0 /TEST 99]", False),
        ("/BBox [0 0 99 99] /Matrix [0 0 0 0 0 0]", False),
        ("/BBox [0 0 99 99] /Matrix [1 1 1 1 0 0]", False),
    ],
)
def test_a_form_and_a_look_need_a_size(words: str, good: bool) -> None:
    """PDFium draws nothing in a place without a size."""
    objects = {
        10: stream(b"0 0 99 99 re f", f"/Type /XObject /Subtype /Form {words}"),
        14: b"<< /Type /Annot /Subtype /Stamp /Rect [50 50 300 300] /AP << /N 10 0 R >> >>",
    }
    for content in (
        pdf(b"/X10 Do", "", objects, (10,)),
        pdf(b"", "/Annots [14 0 R]", objects),
    ):
        assert dark(content) > 0 or not good
        assert is_shown(content) == good
    if not good:
        assert dark(pdf(b"/X10 Do", "", objects, (10,))) == 0


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("kind", "sign"),
    [
        ("ColorSpace", "cs"),
        ("ColorSpace", "CS"),
        ("Shading", "sh"),
        ("ExtGState", "gs"),
        ("Pattern", "scn"),
        ("Pattern", "SCN"),
    ],
)
def test_a_name_that_is_drawn_must_be_in_its_list(kind: str, sign: str) -> None:
    content = f"/C1 {sign}".encode()
    assert is_shown(pdf(b""))
    assert not is_shown(pdf(content, f"/Resources << /{kind} << >> >>"))
    assert not is_shown(pdf(content))


@pytest.mark.covers("FR-22")
def test_a_colour_that_the_page_puts_in_place_of_another_one_is_looked_at() -> None:
    """No content says its name. PDFium takes it for each "g"."""

    def page(space: str) -> bytes:
        return pdf(b"0 g " + FULL_PAGE, f"/Resources << /ColorSpace << /DefaultGray {space} >> >>")

    assert is_shown(page("[/CalGray << /WhitePoint [1 1 1] >>]"))
    assert not is_shown(page("[/ICCBased 20 0 R]"))


@pytest.mark.covers("FR-22")
def test_each_list_of_pages_says_how_many_it_has() -> None:
    """PDFium believes it, and takes another page."""

    def tree(count: int) -> bytes:
        one = f"<< /Type /Page /Parent 3 0 R /Contents 7 0 R {SIZE_OF_PAGE} >>"
        return file(
            {
                1: b"<< /Type /Catalog /Pages 2 0 R >>",
                2: b"<< /Type /Pages /Count 3 /Kids [3 0 R 6 0 R] >>",
                3: f"<< /Type /Pages /Parent 2 0 R /Count {count} /Kids [4 0 R 5 0 R] >>".encode(),
                4: one.encode(),
                5: one.encode(),
                6: one.replace("/Parent 3", "/Parent 2").replace("7 0 R", "8 0 R").encode(),
                7: stream(b""),
                8: stream(FULL_PAGE),
            }
        )

    assert is_shown(tree(2), 2)
    assert dark(tree(2), 2) > 0
    assert not is_shown(tree(1), 2)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("words", "good"),
    [
        ("/Encoding << /Differences [65 /a /b] >> /CharProcs << /a 13 0 R /b 13 0 R >>", True),
        ("/Encoding << /Differences [65 /a /b] >> /CharProcs << /a 13 0 R >>", False),
        ("/Encoding << /Differences [65 /a /b] >> /CharProcs << /b 13 0 R >>", False),
        ("/Encoding /WinAnsiEncoding /CharProcs << >>", False),
    ],
)
def test_a_font_of_drawings_has_each_letter(words: str, good: bool) -> None:
    font = f"<< /Type /Font /Subtype /Type3 /FontBBox [0 0 1000 1000] {words} /FirstChar 65"
    font += " /LastChar 66 /Widths [1000 1000] /FontMatrix [0.001 0 0 0.001 0 0] >>"
    objects = {12: font.encode(), 13: stream(b"1000 0 d0 0 0 900 900 re f")}
    draw = b"BT /T1 90 Tf 50 500 Td (AB) Tj ET"
    content = pdf(draw, "/Resources << /Font << /T1 12 0 R >> >>", objects)
    both = pdf(
        draw,
        "/Resources << /Font << /T1 12 0 R >> >>",
        objects | {12: font.replace(words, "").encode()[:-2] + GOOD_LETTERS + b">>"},
    )
    assert (dark(content) == dark(both) > 0) == good
    assert is_shown(content) == good


@pytest.mark.covers("FR-22")
def test_a_font_without_any_drawing_is_found() -> None:
    """Its signs have no width here. So no width says that a drawing is missing."""
    font = "/Type /Font /Subtype /Type3 /FontBBox [0 0 1000 1000] /FontMatrix [0.001 0 0 0.001 0 0]"
    font += " /FirstChar 65 /LastChar 65 /Widths [0] /Encoding << /Differences [65 /a] >>"

    def page(letters: str) -> bytes:
        words = f"<< {font} /CharProcs << {letters} >> >>"
        objects = {12: words.encode(), 13: stream(b"0 0 d0 0 0 900 900 re f")}
        draw = b"BT /T1 90 Tf 50 500 Td (A) Tj ET"
        return pdf(draw, "/Resources << /Font << /T1 12 0 R >> >>", objects)

    assert dark(page("/a 13 0 R")) > 0
    assert is_shown(page("/a 13 0 R"))
    assert dark(page("")) == 0
    assert not is_shown(page(""))


@pytest.mark.covers("FR-22")
def test_content_with_a_wrong_block_is_found() -> None:
    """PDFium draws what stands before it."""
    packer = zlib.compressobj()
    start = packer.compress(FULL_PAGE) + packer.flush(zlib.Z_FULL_FLUSH)
    wrong = start + b"\x07" * 99  # no block of Deflate has this kind
    assert not is_shown(pdf(b"", "", {8: stream(wrong, "/Filter /FlateDecode")}))
    good = start + packer.flush()
    assert is_shown(pdf(b"", "", {8: stream(good, "/Filter /FlateDecode")}))


@pytest.mark.covers("FR-22")
def test_packed_content_that_does_not_say_so_is_found() -> None:
    """PDFium reads the packed bytes as content, and the page is white."""
    content = pdf(b"", "", {8: stream(zlib.compress(FULL_PAGE))})
    assert dark(content) == 0 < dark(pdf(FULL_PAGE))
    assert not is_shown(content)
    assert is_shown(pdf(FULL_PAGE))


@pytest.mark.covers("FR-22")
def test_a_page_that_names_fonts_but_has_no_content_is_found() -> None:
    """A page that is really empty names nothing."""
    assert is_shown(pages(1))
    assert is_shown(pages(1, page="/Resources << /ProcSet [/PDF] >>"))
    assert not is_shown(pages(1, page="/Resources << /Font << /F 2 0 R >> >>"))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("word", ["Mtrix", "GontDescriptor", "Resource"])
def test_a_word_that_nobody_knows_makes_the_page_not_sure(word: str) -> None:
    known = bare(b"0 0 99 99 re f", "/PieceInfo 20 0 R /PTEX.FileName (TEST)")
    strange = bare(b"0 0 99 99 re f", f"/{word} [2 0 0 2 0 0]")
    assert is_shown(pdf(b"/X10 Do", "", {10: known}, (10,)))
    assert not is_shown(pdf(b"/X10 Do", "", {10: strange}, (10,)))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("name", ["/BBox", "/Matrix"])
def test_a_form_needs_its_place(name: str) -> None:
    words = "/Type /XObject /Subtype /Form /BBox [0 0 99 99] /Matrix [1 0 0 1 9 9]"
    good = stream(b"0 0 99 99 re f", words)
    lost = stream(b"0 0 99 99 re f", words.replace(name, f"{name} 20 0 R /TEST"))

    assert is_shown(pdf(b"/X10 Do", "", {10: good}, (10,)))
    assert not is_shown(pdf(b"/X10 Do", "", {10: lost}, (10,)))


@pytest.mark.covers("FR-22")
def test_a_state_of_drawing_that_is_missing_is_found() -> None:
    page = "/Resources << /ExtGState %s >>"
    assert is_shown(pdf(b"/G1 gs 0 0 9 9 re f", page % "<< /G1 << /LW 1 >> >>"))
    assert not is_shown(pdf(b"/G1 gs 0 0 9 9 re f", page % "20 0 R"))
    assert not is_shown(pdf(b"/G1 gs 0 0 9 9 re f", page % "<< /G1 20 0 R >>"))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "words", ["/Filter 20 0 R", "/Filter [20 0 R]", "/Filter /FlateDecode /DecodeParms 20 0 R"]
)
def test_packed_content_needs_the_words_for_its_packing(words: str) -> None:
    """PDFium takes the packed bytes for the content, and the page is white."""
    assert is_shown(pdf(b"", "", {8: stream(PACKED, "/Filter /FlateDecode")}))
    assert not is_shown(pdf(b"", "", {8: stream(PACKED, words)}))


@pytest.mark.covers("FR-22")
def test_a_form_in_a_pattern_does_not_see_the_list_of_the_page() -> None:
    """On the page the same form is good."""
    objects = {
        10: scan("DCTDecode", SCANS["DCTDecode"]),
        11: bare(b"q 200 0 0 200 50 500 cm /X10 Do Q", "/Resources << >>"),
        13: stream(b"/X11 Do", PATTERN.replace("X10 10", "X11 11")),
    }
    names = "/Pattern << /P1 13 0 R >> /XObject << /X10 10 0 R /X11 11 0 R >>"
    on_page = pdf(b"/X11 Do", f"/Resources << {names} >>", objects)
    in_pattern = pdf(FILL, f"/Resources << {names} >>", objects)
    both = pdf(b"/X11 Do " + FILL, f"/Resources << {names} >>", objects)

    assert dark(on_page) == dark(both) > dark(in_pattern) == 0
    assert is_shown(on_page)
    assert not is_shown(in_pattern)
    assert not is_shown(both)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("lost", [12, 13])
@pytest.mark.parametrize("place", ["list", "pattern"])
def test_the_second_parent_counts_also_when_it_is_not_deeper(place: str, lost: int) -> None:
    """The order of the names must not decide."""
    inner = "/Resources << >>" if place == "pattern" else ""
    good = 25 - lost
    objects = {
        10: scan("DCTDecode", SCANS["DCTDecode"]),
        11: bare(b"q 200 0 0 200 50 500 cm /X10 Do Q", inner),
        14: bare(b"/X11 Do", "/Resources << /XObject << /X10 10 0 R /X11 11 0 R >> >>"),
        15: stream(b"/X11 Do", PATTERN.replace("X10 10", "X11 11")),
        good: bare(b"/X14 Do", "/Resources << /XObject << /X14 14 0 R >> >>"),
        lost: bare(FILL, "/Resources << /Pattern << /P1 15 0 R >> >>"),
    }
    if place == "list":
        objects[16] = bare(b"/X11 Do", "/Resources << /XObject << /X11 11 0 R >> >>")
        objects[lost] = bare(b"/X16 Do", "/Resources << /XObject << /X16 16 0 R >> >>")
    names = "/XObject << /X10 10 0 R /X12 12 0 R /X13 13 0 R >>"

    def page(draw: str) -> bytes:
        return pdf(draw.encode(), f"/Resources << {names} >>", objects)

    assert dark(page(f"/X{good} Do")) > dark(page(f"/X{lost} Do")) == 0
    assert is_shown(page(f"/X{good} Do"))
    assert not is_shown(page(f"/X{lost} Do"))
    assert not is_shown(page("/X12 Do /X13 Do"))


@pytest.mark.covers("FR-22")
def test_a_form_that_is_good_on_the_page_can_be_too_deep_in_another_place() -> None:
    forms = {at: form(b"/X%d Do" % (at + 1), at + 1) for at in range(10, 60)}
    objects = forms | {60: form(b"0 0 300 300 re f", 6)}
    near = b" 1 0 0 1 0 400 cm /X29 Do"

    assert is_shown(pdf(near, "", objects, (10, 29)))
    content = pdf(b"/X10 Do" + near, "", objects, (10, 29))
    assert dark(content) == dark(pdf(near, "", objects, (10, 29))) > 0
    assert not is_shown(content)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("good", [True, False])
def test_a_drawn_letter_takes_the_list_of_the_form_that_writes_it(good: bool) -> None:
    font = LETTER.replace(INNER.encode(), b"")
    own, page = (10, 20) if good else (20, 10)
    words = f"/Resources << /Font << /T1 12 0 R >> /XObject << /X10 {own} 0 R >> >>"
    objects = {
        10: scan("DCTDecode", SCANS["DCTDecode"]),
        11: bare(b"BT /T1 500 Tf 50 50 Td (A) Tj ET", words),
        12: font,
        13: stream(b"1000 0 d0 1000 0 0 1000 0 0 cm /X10 Do"),
    }
    names = f"/Resources << /XObject << /X10 {page} 0 R /X11 11 0 R >> >>"
    content = pdf(b"/X11 Do", names, objects)

    assert (dark(content) > 0) == good
    assert is_shown(content) == good


@pytest.mark.covers("NFR-24")
def test_a_page_with_too_many_parts_ends(monkeypatch: pytest.MonkeyPatch) -> None:
    forms = {number: form(b"", 6) for number in range(10, 30)}
    content = pdf(b" ".join(b"/X%d Do" % one for one in forms), "", forms, tuple(forms))
    monkeypatch.setattr(lost_parts, "MAX_PARTS", 22)  # the page too, and one more look
    assert is_shown(content)
    monkeypatch.setattr(lost_parts, "MAX_PARTS", 21)
    assert not is_shown(content)


def test_another_number_of_pages_than_pdfium_counts_is_broken() -> None:
    """Else the look would be at another page than the picture."""
    file = io.BytesIO()
    PdfDocument(pdf(WORDS)).save(file)
    copy = PdfCopy(file.getvalue())

    lost_parts._Parts(copy, 0, 1)
    with pytest.raises(Broken):
        lost_parts._Parts(copy, 0, 2)


def test_a_lost_part_costs_only_its_own_page() -> None:
    """Both pages have the same list of names, and only the second one draws the lost picture."""
    second = b"<< /Type /Page /Parent 2 0 R /Contents 12 0 R /Resources << /XObject << /X10 10 0 R >> >> >>"
    pages = b"<< /Type /Pages /Count 2 /Kids [7 0 R 11 0 R] /MediaBox [0 0 595 842] >>"
    content = pdf(WORDS, "", {2: pages, 11: second, 12: stream(SCAN)}, (10,))

    assert is_shown(content, 0)
    assert not is_shown(content, 1)


@pytest.mark.covers("NFR-24")
def test_one_big_picture_many_times_ends_in_time(tmp_path: Path) -> None:
    picture = Image.new("L", (6_000, 6_000), 200)
    data = scan("DCTDecode", saved(picture, "JPEG"), 6_000)
    content = pdf(b"1 0 0 1 0 0 cm /X10 Do " * 3_000, "", {10: data}, (10,))

    begin = time.monotonic()
    assert is_shown(content)
    seconds = time.monotonic() - begin
    MEASURED.append(f"one picture of 36 million pixels, drawn 3,000 times: {seconds:.1f} s")
    assert seconds < 20


# --- Content that breaks

CONTENT = b"".join(text(50, 700 - at, f"TEST {at * 7919 % 1009}") for at in range(300))
PACKED = zlib.compress(CONTENT)


def flushed(content: bytes) -> bytes:
    """All of it is there, but not the word for the end. Some programs that write notes do this."""
    packer = zlib.compressobj()
    return packer.compress(content) + packer.flush(zlib.Z_SYNC_FLUSH)


def changed(data: bytes) -> bytes:
    middle = len(data) // 2
    return (
        data[:middle] + bytes(byte ^ 255 for byte in data[middle : middle + 9]) + data[middle + 9 :]
    )


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("data", "filters", "good"),
    [
        (CONTENT, "", True),
        (PACKED, "/FlateDecode", True),
        (PACKED[:-3], "/FlateDecode", True),  # only the check sum is cut
        (flushed(CONTENT), "/FlateDecode", True),
        (PACKED[:-4] + bytes(4), "/FlateDecode", True),  # some programs write no check sum
        (PACKED.hex().encode() + b">", "[/ASCIIHexDecode /FlateDecode]", True),
        (base64.a85encode(PACKED) + b"~>", "[/ASCII85Decode /FlateDecode]", True),
        (base64.a85encode(PACKED), "[/ASCII85Decode /FlateDecode]", True),
        (base64.a85encode(PACKED)[:99], "[/ASCII85Decode /FlateDecode]", False),
        (base64.a85encode(CONTENT), "/ASCII85Decode", False),  # nobody can say if it is cut
        (PACKED, "/FlateDecode /DecodeParms << /Predictor 12 /Columns 9 >>", False),
        (PACKED[: len(PACKED) // 2], "/FlateDecode", False),
        (PACKED[:40], "/FlateDecode", False),
        (PACKED[1:], "/FlateDecode", False),
        (b"", "/FlateDecode", False),
        (b"TEST", "/FlateDecode", False),
        (changed(PACKED), "/FlateDecode", False),
        (flushed(CONTENT)[:-9] + b"\0\0\xff\xff", "/FlateDecode", False),
        (PACKED.hex().encode()[:99], "[/ASCIIHexDecode /FlateDecode]", False),
        (b"\x80\x0b\x60\x50", "/LZWDecode", False),  # our look cannot unpack it
    ],
)
def test_content_that_breaks_is_found(data: bytes, filters: str, good: bool) -> None:
    """The text before the break looks complete, and the rest of the paper is missing."""
    words = f"/Filter {filters}" if filters else ""
    in_form = f"/Type /XObject /Subtype /Form /BBox [0 0 {WIDTH} 842] {words}"

    assert is_shown(pdf(b"", "", {8: stream(data, words)})) == good
    assert is_shown(pdf(b"/X10 Do", "", {10: stream(data, in_form)}, (10,))) == good


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("missing", ["20 0 R", "[8 0 R 20 0 R]"])
def test_content_that_the_file_does_not_have_is_found(missing: str) -> None:
    good = pdf(WORDS)
    assert is_shown(good)
    assert not is_shown(good.replace(b"/Contents 8 0 R", f"/Contents {missing}".encode()))


@pytest.mark.covers("FR-22")
def test_an_empty_list_of_contents_is_like_none() -> None:
    """The lists name a font or a picture, so something was drawn."""
    for good in (pdf(WORDS), pdf(SCAN, "", {10: scan("DCTDecode", SCANS["DCTDecode"])}, (10,))):
        assert is_shown(good)
        assert is_shown(good.replace(b"/Contents 8 0 R", b"/Contents [8 0 R]"))
        for lost in (b"/Contents []", b"/Contents [[]]", b""):
            assert not is_shown(good.replace(b"/Contents 8 0 R", lost))
    # Some programs write the empty back of a sheet like this.
    assert is_shown(pdf(b""))
    assert is_shown(pages(1, page="/Contents []"))


@pytest.mark.covers("FR-22")
def test_a_name_that_no_list_has_is_found() -> None:
    for draw in (
        b" /X99 Do",
        b" /X99 % TEST\n Do",
        b" /X99 " + b"% TEST\n" * 20 + b"Do",
        b" /X99%" + b"T" * 300 + b"\nDo",
        b" /X99%TEST\r%TEST\nDo",
        b" /F99 % 9\n9 % 9\nTf",
    ):
        assert not is_shown(pdf(WORDS + draw))


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize("words", [b"/A%", b"/A ", b"%/A\n", b"/A%\n", b"/A%\n \n", b"/A 1 %\n"])
def test_hostile_remarks_end_in_time(words: bytes) -> None:
    begin = time.monotonic()
    for content in (words * 200_000, b"/A" + words[2:] * 200_000):
        with contextlib.suppress(Broken):
            pdf_copy.names_in(content)
    assert time.monotonic() - begin < 5


@pytest.mark.covers("NFR-24")
def test_a_bomb_in_the_content_ends_in_time(tmp_path: Path) -> None:
    packer = zlib.compressobj(9)
    data = b"".join(packer.compress(bytes(10_000_000)) for _ in range(200)) + packer.flush()
    path = tmp_path / "1"
    path.write_bytes(pdf(b"", "", {8: stream(data, "/Filter /FlateDecode")}))

    begin = time.monotonic()
    assert make_page_image(path, 1, None, LIMITS) is None
    MEASURED.append(f"content of 2 GB, packed: {time.monotonic() - begin:.1f} s")

    tracemalloc.start()
    try:
        assert not is_shown(path.read_bytes())
        assert tracemalloc.get_traced_memory()[1] < 3 * pdf_copy.MAX_CONTENT
    finally:
        tracemalloc.stop()


@pytest.mark.covers("NFR-24")
def test_many_parts_share_one_limit(monkeypatch: pytest.MonkeyPatch) -> None:
    forms = {number: form(WORDS, 10) for number in range(11, 16)}
    content = pdf(b" ".join(b"/X%d Do" % one for one in forms), "", forms, tuple(forms))
    assert is_shown(content)
    monkeypatch.setattr(pdf_copy, "MAX_CONTENT", 3 * len(WORDS))
    assert not is_shown(content)


# --- A picture that is too large for the memory


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize("name", ["DCTDecode", "JPXDecode"])
def test_a_picture_with_too_many_pixels_is_not_shown(
    name: str, monkeypatch: pytest.MonkeyPatch
) -> None:
    page = pdf(SCAN, "", {10: scan(name, SCANS[name])}, (10,))
    monkeypatch.setattr(load_sheet, "MAX_PIXELS", SIDE * SIDE)
    monkeypatch.setattr(load_sheet, "MAX_PIXELS_JPX", SIDE * SIDE)
    assert is_shown(page)
    monkeypatch.setattr(load_sheet, "MAX_PIXELS", SIDE * SIDE - 1)
    monkeypatch.setattr(load_sheet, "MAX_PIXELS_JPX", SIDE * SIDE - 1)
    assert not is_shown(page)


# --- The test page


@pytest.mark.covers("FR-22")
def test_the_test_page_is_nowhere(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    path = tmp_path / "1"
    content = pdf(WORDS + SCAN, "", {10: scan("DCTDecode", SCANS["DCTDecode"])}, (10,))
    path.write_bytes(content)
    document = PdfDocument(content)
    lost_parts.check(document, 0)
    assert len(document) == 1

    with_look, _ = image_worker._drawn(str(path), 1, None, 100_000_000, 2_000)
    monkeypatch.setattr(lost_parts, "check", lambda document, page, before: None)
    without, _ = image_worker._drawn(str(path), 1, None, 100_000_000, 2_000)
    assert with_look.tobytes() == without.tobytes()

    assert make_page_image(path, 2, None, LIMITS) is None
    assert path.read_bytes() == content


# --- Hostile values


@pytest.mark.parametrize(
    ("data", "value"),
    [
        (
            b"<< /A#42 [1 2 0 R (a\\)(b)) <4142>] /B null >>",
            {
                b"/AB": [b"1", Ref(2), b"(a\\)(b)", b"<4142>"],
                b"/B": b"null",
            },
        ),
        (b"% TEST\n/A", b"/A"),
    ],
)
def test_the_values_of_a_file(data: bytes, value: object) -> None:
    assert read(data, 0)[0] == value
    assert plain(b"/#2FA") == b"//A"
    assert read(written(read(data, 0)[0]), 0)[0] == value


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize(
    "data",
    [
        b"",
        b"<<",
        b"]",
        b"[>>",
        b"<< /A >>",
        b"<< [1] 2 >>",
        b"(TEST",
        b"(\\",
        b"[" * 100_000,
        b"<4",
        b"{",
    ],
)
def test_a_hostile_value_is_broken(data: bytes) -> None:
    with pytest.raises(Broken):
        read(data, 0)


@pytest.mark.covers("NFR-24")
def test_a_chain_of_objects_ends() -> None:
    content = b"1 0 obj\n1 0 R\nendobj\nxref\n0 2\n0000000000 65535 f \n0000000000 00000 n \n"
    content += b"trailer\n<< /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF" % content.index(b"xref")
    with pytest.raises(Broken):
        PdfCopy(content).get(Ref(1))
    with pytest.raises(Broken):
        PdfCopy(content.replace(b"0 2\n", b"0 999999999\n"))


@pytest.mark.covers("NFR-24")
def test_a_form_that_draws_itself_ends() -> None:
    """It has no end, so nobody can say that PDFium draws all of it."""
    assert not is_shown(pdf(b"/X10 Do", "", {10: form(b"/X10 Do", 10)}, (10,)))
    lists = "/Resources << /XObject << /X10 10 0 R /X11 11 0 R >> >>"
    both = bare(b"/X10 Do /X11 Do " * 9, lists)
    assert not is_shown(pdf(b"/X10 Do", "", {10: both, 11: both}, (10,)))
