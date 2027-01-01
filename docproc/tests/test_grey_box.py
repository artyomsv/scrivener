"""T-DOC-18: a page with a small broken picture has a grey box, and a large one is refused (L87)."""

import struct
import time
import zlib
from pathlib import Path

import pytest
from PIL import Image

from docproc import grey_box, image_worker, load_sheet
from docproc.page_image import make_page_image
from docproc.pdf_copy import Broken
from docproc.scan import MAX_MEMORY
from tests.pdfs import pdf, stream, text
from tests.samples import MEASURED
from tests.test_lost_parts import LETTER as DRAWN_LETTER
from tests.test_page_image import LIMITS, SCANS, answer_with, scan

# One point of this page is exactly two pixels.
SIDE = 1_000
WORDS = text(100, 500, "TEST " * 12, size=20)
CUT = SCANS["DCTDecode"][:200]
GOOD, BAD = scan("DCTDecode", SCANS["DCTDecode"]), scan("DCTDecode", CUT)
NAMES = "/Resources << /XObject << /X10 10 0 R >> >>"
SQUARE = f"/Type /XObject /Subtype /Form /BBox [0 0 1 1] {NAMES}"
TILE = f"/Type /Pattern /PatternType 1 /TilingType 1 /BBox [0 0 40 40] /XStep 40 /YStep 40 {NAMES}"
NOTE = "<< /Type /Annot /F 4 /AP << /N 11 0 R >>"


@pytest.fixture
def path(tmp_path: Path) -> Path:
    return tmp_path / "1"


def page(
    draw: bytes,
    picture: bytes = BAD,
    objects: dict[int, bytes] | None = None,
    lists: str = "",
    words: str = "",
) -> bytes:
    """A page with a text, and then what "draw" says. "lists" has more names for it."""
    content = pdf(
        WORDS + draw,
        f"/MediaBox [0 0 {SIDE} {SIDE}] {words}",
        {10: picture} | (objects or {}),
        (10, 11, 12),
    )
    return content.replace(b" /XObject << /X6", f" {lists} /XObject << /X6".encode(), 1)


def at(x: float, y: float, width: float, height: float, name: int = 10) -> bytes:
    return f"q {width} 0 0 {height} {x} {y} cm /X{name} Do Q ".encode()


def drawn(path: Path, content: bytes) -> tuple[Image.Image, bool] | None:
    """The picture, and if the page is unsure. None: the page is refused."""
    path.write_bytes(content)
    try:
        picture, _, unsure = image_worker._drawn(str(path), 1, None, 100_000_000, 2 * SIDE)
    except Broken:
        return None
    return picture, unsure


def grey_part(picture: Image.Image) -> float:
    """Percent of the page that has the grey of the box. PDFium rounds it in a turned box.

    The edges of the letters have some such pixels too, far below 0.01%.
    """
    near = picture.convert("L").histogram()[grey_box.GREY - 2 : grey_box.GREY + 3]
    return sum(near) * 100 / (picture.width * picture.height)


# --- The limit


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("height", "percent"), [(1, 0.1), (49.5, 4.95), (50, 5), (50.5, None), (51, None), (900, None)]
)
def test_a_broken_picture_covers_at_most_5_percent(
    path: Path, height: float, percent: float | None
) -> None:
    """One row of pixels more than 5% is too much."""
    found = drawn(path, page(at(0, 90, SIDE, height)))

    if percent is None:
        assert found is None
        return
    assert found is not None
    picture, unsure = found
    assert unsure
    assert grey_part(picture) == pytest.approx(percent, abs=0.01)


@pytest.mark.covers("FR-22")
def test_a_good_picture_of_any_size_has_no_box(path: Path) -> None:
    found = drawn(path, page(at(0, 0, SIDE, SIDE), GOOD))

    assert found is not None
    assert not found[1]
    assert grey_part(found[0]) < 0.01


# --- The area at each place. Each picture is below the limit in the first content, and above in the second


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("small", "large", "percent"),
    [
        (b"141 141 -141 141 400 600 cm /X10 Do", b"162 162 -162 162 400 600 cm /X10 Do", 3.98),
        (b"0 200 -200 0 400 600 cm /X10 Do", b"0 200 -300 0 400 600 cm /X10 Do", 4),
        (b"-200 0 0 -200 400 900 cm /X10 Do", b"-200 0 0 -300 400 950 cm /X10 Do", 4),
        (b"200 0 100 200 400 600 cm /X10 Do", b"200 0 700 260 50 600 cm /X10 Do", 4),
        # Cut by a clip. Without the clip the picture covers all of the page.
        (
            b"0 0 1000 40 re W n 1000 0 0 1000 0 0 cm /X10 Do",
            b"0 0 1000 60 re W n 1000 0 0 1000 0 0 cm /X10 Do",
            4,
        ),
        (
            b"100 600 m 400 600 l 250 800 l h W n 1000 0 0 1000 0 0 cm /X10 Do",
            b"100 600 m 400 600 l 250 950 l h W n 1000 0 0 1000 0 0 cm /X10 Do",
            3,
        ),
        # Cut by the edge of the page.
        (b"1000 0 0 1000 960 0 cm /X10 Do", b"1000 0 0 1000 940 0 cm /X10 Do", 4),
        # In a form, which has a clip of its own.
        (b"200 0 0 200 0 600 cm /X11 Do", b"300 0 0 200 0 600 cm /X11 Do", 4),
        (b"1000 0 0 40 0 600 cm /X12 Do", b"1000 0 0 60 0 600 cm /X12 Do", 4),
        # In a pattern that draws it 100 or 625 times.
        (
            b"/Pattern cs /P1 scn 0 600 400 400 re f",
            b"/Pattern cs /P1 scn 0 0 1000 1000 re f",
            4,
        ),
    ],
    ids=[
        "turned by 45",
        "turned by 90",
        "mirrored",
        "slanted",
        "clip",
        "clip with three corners",
        "edge of the page",
        "form",
        "form in a form",
        "pattern",
    ],
)
def test_the_area_is_right_at_each_place(
    path: Path, small: bytes, large: bytes, percent: float
) -> None:
    objects = {
        11: stream(b"/X10 Do", SQUARE),
        12: stream(b"/X11 Do", SQUARE.replace("/X10 10", "/X11 11")),
        13: stream(b"20 0 0 20 10 10 cm /X10 Do", f"{TILE} /PaintType 1"),
    }

    def content(draw: bytes) -> bytes:
        return page(b"q " + draw + b" Q", objects=objects, lists="/Pattern << /P1 13 0 R >>")

    found = drawn(path, content(small))
    assert found is not None
    assert found[1]
    assert grey_part(found[0]) == pytest.approx(percent, abs=0.1)
    assert drawn(path, content(large)) is None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("kind", "form"),
    [
        ("/Subtype /Stamp", ""),
        ("/Subtype /Widget /FT /Btn /T (TEST) /Ff 65536", "/AcroForm << /Fields [14 0 R] >>"),
        ("/Subtype /Widget /FT /Btn /T (TEST) /Ff 65536", ""),  # no form names this field
    ],
)
def test_a_note_and_a_field_have_their_box(path: Path, kind: str, form: str) -> None:
    def content(width: int) -> bytes:
        objects = {
            1: f"<< /Type /Catalog /Pages 2 0 R {form} >>".encode(),
            11: stream(b"/X10 Do", SQUARE),
            14: f"{NOTE} {kind} /Rect [0 700 {width} 900] >>".encode(),
        }
        return page(b"", objects=objects, words="/Annots [14 0 R]")

    found = drawn(path, content(200))
    assert found is not None
    assert found[1]
    assert grey_part(found[0]) == pytest.approx(4, abs=0.1)
    assert drawn(path, content(300)) is None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("turn", [90, 180, 270])
def test_a_turned_page_has_the_same_area(path: Path, turn: int) -> None:
    found = drawn(path, page(at(0, 600, 100, 400), words=f"/Rotate {turn}"))

    assert found is not None
    assert grey_part(found[0]) == pytest.approx(4, abs=0.01)
    assert drawn(path, page(at(0, 400, 100, 600), words=f"/Rotate {turn}")) is None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("words", "width", "height"),
    [
        # A quarter of the page shows.
        ("/CropBox [0 0 500 500]", 500, 500),
        ("/CropBox [0 0 500 500] /Rotate 90", 500, 500),
        ("/MediaBox [-300 -200 700 800]", 1_000, 1_000),
        ("/UserUnit 3", 1_000, 1_000),
    ],
    ids=["crop box", "turned crop box", "page that does not begin at 0", "unit"],
)
def test_the_area_is_a_part_of_what_shows(path: Path, words: str, width: int, height: int) -> None:
    def content(percent: int) -> bytes:
        # One half of the picture is outside of the page.
        left = -300 if "-300" in words else 0
        draw = at(left - width, 100, 2 * width, height * percent / 100)
        whole = page(draw, words="" if "MediaBox" in words else words)
        return whole.replace(b"/MediaBox [0 0 1000 1000]", words.encode()) if left else whole

    found = drawn(path, content(4))
    assert found is not None
    assert found[1]
    assert grey_part(found[0]) == pytest.approx(4, abs=0.1)
    assert drawn(path, content(6)) is None


# --- All places count together


@pytest.mark.covers("FR-22")
def test_two_small_broken_pictures_are_too_large_together(path: Path) -> None:
    """Each alone is good."""
    one, other = at(0, 600, 100, 300), at(500, 600, 100, 300, 11)
    objects = {11: scan("DCTDecode", CUT[:-1])}
    for alone in (one, other):
        found = drawn(path, page(alone, objects=objects))
        assert found is not None
        assert grey_part(found[0]) == pytest.approx(3, abs=0.01)

    assert drawn(path, page(one + other, objects=objects)) is None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(("times", "good"), [(25, True), (26, False)])
def test_each_use_of_one_picture_counts(path: Path, times: int, good: bool) -> None:
    """Each use covers 0.2%."""
    draw = b"".join(at(50 * (n % 20), 600 + 50 * (n // 20), 50, 40) for n in range(times))
    found = drawn(path, page(draw))

    assert (found is not None) == good
    if found is not None:
        assert grey_part(found[0]) == pytest.approx(5, abs=0.01)


@pytest.mark.covers("FR-22")
def test_a_place_that_is_covered_twice_counts_once(path: Path) -> None:
    found = drawn(path, page(at(0, 600, 100, 300) * 5))

    assert found is not None
    assert grey_part(found[0]) == pytest.approx(3, abs=0.01)


# --- The area is not known, or nobody sees the box


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("place", ["letter", "tile without a colour", "mask of a state"])
def test_a_page_whose_area_is_not_known_is_refused(path: Path, place: str) -> None:
    """The picture is small there. Its good twin is shown."""
    small = b"20 0 0 20 10 10 cm /X10 Do"
    in_mask = b"40 0 0 40 0 900 cm /X10 Do"  # the place that the state paints
    group = "/Group << /S /Transparency /CS /DeviceGray >>"
    draw, lists, objects = {
        "letter": (
            b"BT /T1 50 Tf 50 700 Td (A) Tj ET",
            "",
            {14: DRAWN_LETTER, 13: stream(b"1000 0 d0 900 0 0 900 0 0 cm /X10 Do")},
        ),
        "tile without a colour": (
            b"/C1 cs 0 /P1 scn 0 900 40 40 re f",
            "/ColorSpace << /C1 [/Pattern /DeviceGray] >> /Pattern << /P1 13 0 R >>",
            {13: stream(small, f"{TILE} /PaintType 2")},
        ),
        "mask of a state": (
            b"q /G1 gs 0 900 40 40 re f Q",
            "/ExtGState << /G1 << /SMask << /S /Luminosity /G 13 0 R >> >> >>",
            {13: stream(in_mask, f"{SQUARE} {group}".replace("0 0 1 1", "0 0 999 999"))},
        ),
    }[place]

    def content(picture: bytes, more: bytes = b"") -> bytes:
        whole = page(draw + b" " + more, picture, objects, lists)
        return whole.replace(b"/Font <<", b"/Font << /T1 14 0 R", 1) if 14 in objects else whole

    found = drawn(path, content(GOOD))
    assert found is not None
    assert not found[1]
    assert drawn(path, content(BAD)) is None
    # A second place that is good does not help. Alone it is shown.
    good = at(0, 600, 50, 50)
    assert drawn(path, content(BAD, good)) is None
    alone = drawn(path, page(good))
    assert alone is not None
    assert grey_part(alone[0]) == pytest.approx(0.25, abs=0.01)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "draw",
    [
        at(3_000, 600, 50, 50),
        b"q 0 0 0 0 0 0 cm /X10 Do Q",
        at(0, 600, 50, 50) + b"1 g 0 600 50 50 re f",
        b"q /G1 gs " + at(0, 600, 50, 50) + b"Q",
        b"(/X10 Do) pop",  # only a text
    ],
    ids=["outside", "without a size", "behind a white area", "see-through", "not drawn"],
)
def test_a_box_that_nobody_would_see_is_refused(path: Path, draw: bytes) -> None:
    assert drawn(path, page(draw, lists="/ExtGState << /G1 << /ca 0.2 >> >>")) is None


# --- A state of the page that makes a grey box look like a white one


LOGO = at(0, 900, 100, 90)  # 0.9% of the page, and each state is on another part
WHOLE = at(0, 0, SIDE, SIDE)
ON_WHITE, ON_GREY = (b"%s g 0 0 1000 1000 re f " % one for one in (b"1", b"0.4"))
GRADIENT = (
    "<< /ShadingType 2 /ColorSpace /DeviceGray /Coords [0 0 1000 0] /Function"
    " << /FunctionType 2 /Domain [0 1] /N 1 /C0 [0] /C1 [1] >> >>"
)
# A grey and a white become white, and what is darker becomes black.
STEEP = stream(b"{ 0.3 gt { 1 } { 0 } ifelse }", "/FunctionType 4 /Domain [0 1] /Range [0 1]")


def in_state(draw: bytes) -> bytes:
    return b"q /G1 gs " + draw + b"Q "


def state(words: str) -> str:
    return f"/ExtGState << /G1 << {words} >> >>"


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("ground", "words"),
    [
        (ON_WHITE, "/BM /ColorBurn"),
        (ON_GREY, "/BM /Darken"),
        (ON_GREY, "/BM [/Darken /Normal]"),
        (b"", "/TR 15 0 R"),
        (b"", "/TR2 15 0 R"),
        (b"", "/TR [15 0 R 15 0 R 15 0 R 15 0 R]"),
    ],
    ids=["ColorBurn", "Darken", "list of modes", "TR", "TR2", "four functions"],
)
def test_a_large_picture_that_a_state_hides_is_refused(
    path: Path, ground: bytes, words: str
) -> None:
    """The box over the whole page would look like no box. Only the one of the logo would show."""
    draw, objects = ground + in_state(WHOLE) + LOGO, {15: STEEP}
    good = drawn(path, page(draw, GOOD, objects, state(words)))

    assert good is not None
    assert not good[1]
    assert sum(good[0].convert("L").histogram()[:60]) > 0.9 * 4 * SIDE**2
    assert drawn(path, page(draw, BAD, objects, state(words))) is None
    # Without the large one it is not known either: nobody calculates where a state counts.
    assert drawn(path, page(ground + in_state(b"") + LOGO, BAD, objects, state(words))) is None
    assert drawn(path, page(ground + LOGO, BAD, objects)) is not None


@pytest.mark.covers("FR-22")
def test_a_picture_that_shows_only_at_its_edge_is_refused(path: Path) -> None:
    """One broken picture is enough: the page is white below it, but for a small part."""
    draw = b"1 g 0 20 1000 980 re f " + in_state(WHOLE)

    assert drawn(path, page(draw, GOOD, lists=state("/BM /ColorBurn"))) is not None
    assert drawn(path, page(draw, BAD, lists=state("/BM /ColorBurn"))) is None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("place", ["around a form", "in a form", "around a tile", "in a note"])
def test_a_state_counts_at_each_place(path: Path, place: str) -> None:
    own = f"/Type /XObject /Subtype /Form /BBox [0 0 1 1] {NAMES[:-2]} {state('/BM /Darken')} >>"
    look = {11: stream(b"/G1 gs /X10 Do", own)}
    draw, lists, words, objects = {
        "around a form": (
            in_state(b"1000 0 0 1000 0 0 cm /X11 Do "),
            state("/BM /Darken"),
            "",
            {11: stream(b"/X10 Do", SQUARE)},
        ),
        "in a form": (b"q 1000 0 0 1000 0 0 cm /X11 Do Q ", "", "", look),
        "around a tile": (
            in_state(b"/Pattern cs /P1 scn 0 0 1000 1000 re f "),
            f"{state('/BM /Darken')} /Pattern << /P1 13 0 R >>",
            "",
            {13: stream(b"40 0 0 40 0 0 cm /X10 Do", f"{TILE} /PaintType 1")},
        ),
        "in a note": (
            b"",
            "",
            "/Annots [14 0 R]",
            look | {14: f"{NOTE} /Subtype /Stamp /Rect [0 0 1000 1000] >>".encode()},
        ),
    }[place]

    def content(picture: bytes) -> bytes:
        return page(ON_GREY + draw + LOGO, picture, objects, lists, words)

    assert drawn(path, content(GOOD)) is not None
    assert drawn(path, content(BAD)) is None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "words",
    [f"/BM /{one}" for one in ("Normal", "Compatible", "Multiply")]
    + ["/BM [/Multiply /Normal]", "/TR /Identity", "/TR2 /Default", "/ca 0.5", "/SMask /None"],
)
def test_a_state_that_hides_nothing_is_good(path: Path, words: str) -> None:
    """A pen that marks a text mixes its yellow with "Multiply". On each ground the area is right."""
    for ground in (b"", ON_GREY, b"1 1 0 rg 0 0 1000 1000 re f "):
        found = drawn(
            path, page(ground + in_state(b"0 400 50 50 re f ") + LOGO, lists=state(words))
        )
        assert found is not None
        assert found[1]
        assert grey_part(found[0]) == pytest.approx(0.9, abs=0.01)
        assert drawn(path, page(ground + in_state(WHOLE) + LOGO, lists=state(words))) is None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("place", ["state", "note", "gradient"])
@pytest.mark.parametrize(
    "mode",
    [
        "Screen",
        "Overlay",
        "Darken",
        "Lighten",
        "ColorDodge",
        "ColorBurn",
        "HardLight",
        "SoftLight",
        "Difference",
        "Exclusion",
        "Hue",
        "Saturation",
        "Color",
        "Luminosity",
    ],
)
def test_each_other_mode_is_refused(path: Path, place: str, mode: str) -> None:
    """Also when it is on another part of the page."""
    note = f"<< /Type /Annot /Subtype /Square /Rect [0 400 50 450] /BM /{mode} >>".encode()
    run = f"<< /PatternType 2 /Shading {GRADIENT} /ExtGState << /BM /{mode} >> >>".encode()
    draw, lists, words = {
        "state": (in_state(b"0 400 50 50 re f "), state(f"/BM /{mode}"), ""),
        "note": (b"", "", "/Annots [14 0 R]"),
        "gradient": (b"/Pattern cs /P1 scn 0 400 50 50 re f ", "/Pattern << /P1 15 0 R >>", ""),
    }[place]
    objects = {14: note, 15: run}

    assert drawn(path, page(draw + LOGO, GOOD, objects, lists, words)) is not None
    assert drawn(path, page(draw + LOGO, BAD, objects, lists, words)) is None


# --- A field that no form names. The worker draws the page once more for it and joins both drawings


FAINT = "/ExtGState << /G1 << /ca 0.01 >> >>"


def with_field(
    draw: bytes, picture: bytes, place: str, look: bytes = b"/X10 Do", form: str = ""
) -> bytes:
    """A page with a button at this place. Without "form" nothing names it, as in a split file."""
    objects = {
        1: f"<< /Type /Catalog /Pages 2 0 R {form} >>".encode(),
        11: stream(look, SQUARE.replace("/Resources <<", f"/Resources << {FAINT}")),
        14: f"{NOTE} /Subtype /Widget /FT /Btn /T (TEST) /Ff 65536 /Rect [{place}] >>".encode(),
    }
    return page(draw, picture, objects, words="/Annots [14 0 R]")


def dark_part(picture: Image.Image) -> float:
    """Percent of the page that is nearly black."""
    dark = picture.convert("L").histogram()[:60]
    return sum(dark) * 100 / (picture.width * picture.height)


DARK_FIELD = b"0.4 g 0 0 1 1 re f"


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("draw", "place", "look"),
    [
        (ON_GREY + LOGO, "0 0 1000 1000", b"/X10 Do"),
        (b"0.4 g 0 200 1000 200 re f " + LOGO, "0 200 1000 400", b"/X10 Do"),
        (b"0 0.4 0 rg 0 200 1000 200 re f " + LOGO, "0 200 1000 400", b"/X10 Do"),
        # The picture is used once, and 4% of the page show its box.
        (b"0.4 g 0 200 1000 160 re f ", "0 200 1000 400", b"/X10 Do"),
        # The other way round: the field is good and dark, and the picture is behind it.
        (at(0, 200, SIDE, 200) + LOGO, "0 200 1000 400", DARK_FIELD),
    ],
    ids=["whole page", "band", "green band", "used once", "behind the field"],
)
def test_a_large_picture_that_the_joined_drawings_hide_is_refused(
    path: Path, draw: bytes, place: str, look: bytes
) -> None:
    """The darkest pixel counts there. So the box is lost, but the real picture would show."""
    good = drawn(path, with_field(draw, GOOD, place, look))

    assert good is not None
    assert not good[1]
    assert dark_part(good[0]) > 3
    assert drawn(path, with_field(draw, BAD, place, look)) is None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("form", ["", "/AcroForm << /Fields [14 0 R] >>"])
def test_a_small_box_that_the_joined_drawings_hide_is_refused(path: Path, form: str) -> None:
    """Both boxes cover 1.4%. A field that the form names is drawn with the page, so its box shows."""
    draw = b"0.4 g 0 200 1000 200 re f " + LOGO
    found = drawn(path, with_field(draw, BAD, "0 250 100 300", form=form))

    assert (found is not None) == bool(form)
    if found is not None:
        assert grey_part(found[0]) == pytest.approx(1.4, abs=0.01)


@pytest.mark.covers("FR-22")
def test_a_nearly_clear_picture_that_the_joined_drawings_hide_counts(path: Path) -> None:
    """Its grey and its white differ by one or two steps, also below the two that PDFium can round."""
    place, look = "0 0 1000 1000", b"/G1 gs /X10 Do"

    assert drawn(path, with_field(ON_GREY + LOGO, GOOD, place, look)) is not None
    assert drawn(path, with_field(ON_GREY + LOGO, BAD, place, look)) is None
    assert drawn(path, with_field(ON_GREY + LOGO, BAD, "0 0 50 50", look)) is not None


@pytest.mark.covers("FR-22")
def test_a_field_that_no_form_names_does_not_hide_a_box_beside_it(path: Path) -> None:
    """A box on a dark ground is in both drawings, and the one of the field is on white."""
    draw = b"0.4 g 0 500 1000 500 re f " + LOGO
    for look, percent in ((b"/X10 Do", 1.9), (DARK_FIELD, 0.9)):
        found = drawn(path, with_field(draw, BAD, "0 250 100 350", look))
        assert found is not None
        assert found[1]
        assert grey_part(found[0]) == pytest.approx(percent, abs=0.01)


@pytest.mark.covers("FR-22")
def test_the_page_cannot_change_the_colour_of_the_box(path: Path) -> None:
    """A page can put a colour of its own in place of a usual grey. Here it makes grey white."""
    lists = "/ColorSpace << /DefaultGray [/ICCBased 15 0 R] >>"
    found = drawn(path, page(LOGO, BAD, {15: stream(grey_profile(), "/N 1")}, lists))

    assert found is not None
    assert grey_part(found[0]) == pytest.approx(0.9, abs=0.01)


def grey_profile() -> bytes:
    """A colour profile with one curve: from 0.4 on each grey is white."""
    white = struct.pack(">3i", 63_190, 65_536, 54_061)
    curve = struct.pack(">4s4xI6H", b"curv", 6, 0, 0, *[65_535] * 4)
    table = struct.pack(">I4sII4sII", 2, b"wtpt", 156, 20, b"kTRC", 176, len(curve))
    head = struct.pack(">I4xI4s4s4s", 176 + len(curve), 0x02100000, b"mntr", b"GRAY", b"XYZ ")
    head += struct.pack(">6H4s28x", 1970, 1, 1, 0, 0, 0, b"acsp") + white
    return head.ljust(128, b"\0") + table + b"XYZ \0\0\0\0" + white + curve


# --- The box


@pytest.mark.covers("FR-22")
def test_the_box_hides_nothing_around_it(path: Path) -> None:
    """The words on the box stand on it, and each pixel outside of it is the same as without it."""
    left, above, right, below = 150, 2 * (SIDE - 540), 550, 2 * (SIDE - 490)
    behind = f"q 200 0 0 50 {left // 2} 490 cm /X10 Do Q ".encode()
    content = page(b"").replace(WORDS, behind + WORDS)
    content = content.replace(
        b"/Length %d >>\nstream\n%s" % (len(WORDS), behind),
        b"/Length %d >>\nstream\n%s" % (len(WORDS + behind), behind),
    )
    found, plain = drawn(path, content), drawn(path, page(b""))
    assert found is not None
    assert plain is not None
    picture, without = found[0].convert("L"), plain[0].convert("L")
    assert not plain[1]

    inside = picture.crop((left, above, right, below))
    assert inside.getextrema() == (0, grey_box.GREY)  # black words, and no white
    for one in (picture, without):
        one.paste(255, (left, above, right, below))
    assert picture.tobytes() == without.tobytes()
    assert picture.getextrema()[0] == 0


def test_the_grey_is_seen_on_white_and_on_black() -> None:
    """The contrast of WCAG 2.2. A part of a page that a person must see needs 3."""
    light = ((grey_box.GREY / 255 + 0.055) / 1.055) ** 2.4

    assert min(1.05 / (light + 0.05), (light + 0.05) / 0.05) >= 4.5


# --- Which faults of a picture count


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("picture", "objects"),
    [
        (scan("DCTDecode", b""), {}),
        (scan("DCTDecode", SCANS["DCTDecode"][:-2]), {}),
        (scan("JPXDecode", SCANS["JPXDecode"][:-20]), {}),
        (scan("JPXDecode", b"TEST"), {}),
        (scan("FlateDecode", SCANS["FlateDecode"][:-20]), {}),
        (scan("FlateDecode", zlib.compress(bytes(400))), {}),
        (scan("RunLengthDecode", SCANS["RunLengthDecode"][:1_000]), {}),
        (scan("JBIG2Decode", b"TEST" * 9).replace(b"Component 8", b"Component 1"), {}),
        (scan("CCITTFaxDecode", b"TEST").replace(b"Component 8", b"Component 1"), {}),
        (
            scan("DCTDecode", SCANS["DCTDecode"]).replace(b" /Filter", b" /SMask 15 0 R /Filter"),
            {15: BAD},
        ),
    ],
    ids=["empty", "cut", "JPX cut", "JPX", "Deflate cut", "rows", "RL", "JBIG2", "fax", "mask"],
)
def test_each_kind_of_broken_picture_gets_a_box(
    path: Path, picture: bytes, objects: dict[int, bytes]
) -> None:
    if b"CCITTFax" in picture:
        words = b"/DecodeParms << /K -1 /Columns 400 /Rows 400 >> /Filter"
        picture = picture.replace(b"/Filter", words)
    found = drawn(path, page(at(0, 600, 200, 200), picture, objects))

    assert found is not None
    assert found[1]
    assert grey_part(found[0]) == pytest.approx(4, abs=0.01)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "picture",
    [
        b"null",
        b"<< /Subtype /Image >>",
        BAD.replace(b"/Filter", b"/Filtre"),
        BAD.replace(b"/Filter", b"/TEST 1 /Filter"),
        scan("TEST", CUT),
        scan("DCTDecode", SCANS["DCTDecode"], 399),  # another size than the one inside
        BAD.replace(b"/Subtype /Image", b"/Subtype /Form"),
    ],
)
def test_a_picture_that_nobody_knows_is_refused(path: Path, picture: bytes) -> None:
    """The place has 0.25% of the page."""
    assert drawn(path, page(at(0, 600, 50, 50), BAD)) is not None
    assert drawn(path, page(at(0, 600, 50, 50), picture)) is None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "fault",
    [
        b"/X99 Do",  # the list does not have it
        b"/G9 gs",
        b"q 50 0 0 50 500 600 cm BI /BPC 8 /CS /G /F /DCT ID " + SCANS["DCTDecode"] + b"\nEI Q",
    ],
    ids=["picture that is missing", "state that is missing", "picture in the content"],
)
def test_one_more_fault_of_the_page_is_enough(path: Path, fault: bytes) -> None:
    small = at(0, 600, 50, 50)
    assert drawn(path, page(small + fault, GOOD)) is None
    assert drawn(path, page(small + fault)) is None


@pytest.mark.covers("FR-22")
def test_content_that_breaks_is_refused_also_with_a_box(path: Path) -> None:
    draw = WORDS + at(0, 600, 50, 50)
    packed = zlib.compress(draw)
    for data, good in ((packed, True), (packed[:-10], False)):
        found = drawn(path, page(b"", objects={8: stream(data, "/Filter /FlateDecode")}))
        assert (found is not None) == good


# --- The worker, its time and its memory


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(("picture", "unsure"), [(GOOD, False), (BAD, True)])
def test_the_worker_says_that_a_page_is_unsure(path: Path, picture: bytes, unsure: bool) -> None:
    path.write_bytes(page(at(0, 600, 200, 200), picture))
    image = make_page_image(path, 1, None, LIMITS)

    assert image is not None
    assert image.unsure is unsure


@pytest.mark.covers("NFR-24")
def test_a_small_broken_picture_many_times_ends_in_time(path: Path) -> None:
    draw = b"".join(at(n % 500, 600, 50, 40) for n in range(20_000))
    path.write_bytes(page(draw))

    begin = time.monotonic()
    image = make_page_image(path, 1, None, LIMITS)
    seconds = time.monotonic() - begin
    MEASURED.append(f"a small broken picture, drawn 20,000 times: {seconds:.1f} s")
    assert image is not None
    assert image.unsure
    assert seconds < 30


@pytest.mark.covers("NFR-24")
def test_a_bomb_in_a_small_picture_ends_in_time(path: Path) -> None:
    """Our code stops behind the last row that the picture should have."""
    packer = zlib.compressobj(9)
    data = b"".join(packer.compress(bytes(10_000_000)) for _ in range(200)) + packer.flush()
    path.write_bytes(page(at(0, 600, 50, 50), scan("FlateDecode", data)))

    begin = time.monotonic()
    image = make_page_image(path, 1, None, LIMITS)
    seconds = time.monotonic() - begin
    MEASURED.append(f"a small picture of 2 GB, packed: {seconds:.1f} s")
    assert image is not None
    assert image.unsure
    assert seconds < 20


@pytest.mark.covers("NFR-24")
def test_a_small_picture_with_too_many_pixels_is_refused(
    path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """L82 counts for a broken one too. It has all its rows, and only its end is gone."""
    content = page(at(0, 600, 50, 50), scan("FlateDecode", SCANS["FlateDecode"][:-20]))
    monkeypatch.setattr(load_sheet, "MAX_PIXELS", 400 * 400)
    assert drawn(path, content) is not None
    monkeypatch.setattr(load_sheet, "MAX_PIXELS", 400 * 400 - 1)
    assert drawn(path, content) is None


@pytest.mark.covers("NFR-24")
def test_a_box_beside_a_huge_picture_fits_into_the_memory(path: Path) -> None:
    """The good picture has nearly as many pixels as L82 permits."""
    side = 17_000
    packer = zlib.compressobj(1)
    rows = b"".join(packer.compress(bytes(side)) for _ in range(side)) + packer.flush()
    objects = {11: scan("FlateDecode", rows, side)}
    path.write_bytes(page(at(0, 0, 400, 400, 11) + at(0, 600, 50, 50), BAD, objects))

    begin = time.monotonic()
    answer = answer_with(path, MAX_MEMORY)
    MEASURED.append(f"a box beside 289 million pixels: {time.monotonic() - begin:.1f} s")
    assert answer is not None
    assert b'"unsure": true' in answer
