"""T-DOC-18: a function or a gradient that has less content than it says is found."""

import pytest

from docproc import pdf_data
from docproc.pdf_copy import Broken, PdfCopy, Ref
from tests.good_files import FULL, POWER, named, patches, shading
from tests.pdfs import stream
from tests.test_lost_parts import dark, is_shown

SAMPLES = "/FunctionType 0 /Domain [0 1] /Range [0 1] /Size [256] /BitsPerSample 8"
PROGRAM = "/FunctionType 4 /Domain [0 1] /Range [0 1]"
FALLING = bytes(range(255, -1, -1))


def filled(function: bytes) -> bytes:
    """A black page, painted with an ink. Without its function PDFium paints it white."""
    space = "[/Separation /TEST /DeviceGray 20 0 R]"
    return named(b"/TESTC cs 1 scn " + FULL, f"/ColorSpace << /TESTC {space} >>", {20: function})


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("words", "whole", "broken"),
    [
        (SAMPLES, FALLING, FALLING[:255]),
        (SAMPLES, FALLING, b""),
        (PROGRAM, b"{ 1 exch sub }", b""),
        (PROGRAM, b"{ 1 exch sub }", b"{ 1 exch"),
    ],
)
def test_an_ink_without_its_whole_function_is_found(
    words: str, whole: bytes, broken: bytes
) -> None:
    good, lost = filled(stream(whole, words)), filled(stream(broken, words))
    assert dark(good) > 100_000
    assert dark(lost) == 0
    assert is_shown(good)
    assert not is_shown(lost)


@pytest.mark.covers("FR-22")
def test_the_limits_of_a_function_are_all_there() -> None:
    for words, good in (("", True), ("/Decode [0 1]", True), ("/Decode [0 1 0 1]", False)):
        assert is_shown(filled(stream(FALLING, f"{SAMPLES} {words}"))) == good


CORNERS = "/BitsPerCoordinate 8 /BitsPerComponent 8 /Decode [0 595 0 842 0 1]"
TRIANGLE = bytes([0, 0, 0, 0, 0, 255, 0, 0, 0, 0, 255, 0])
NEXT = bytes([1, 255, 255, 0])
ROWS = bytes([0, 0, 0, 255, 0, 0, 0, 255, 0, 255, 255, 0])
MESHES: dict[str, tuple[str, bytes, bytes]] = {
    "corners": ("/ShadingType 4 /BitsPerFlag 8", TRIANGLE, TRIANGLE[:-1]),
    "one more corner": ("/ShadingType 4 /BitsPerFlag 8", TRIANGLE + NEXT, TRIANGLE + NEXT[:3]),
    "grid": ("/ShadingType 5 /VerticesPerRow 2", ROWS, ROWS[:9]),
    "two corners": ("/ShadingType 4 /BitsPerFlag 8", TRIANGLE, TRIANGLE[:8]),
    "only a later corner": ("/ShadingType 4 /BitsPerFlag 8", TRIANGLE, NEXT),
    "no corner": ("/ShadingType 4 /BitsPerFlag 8", TRIANGLE, b""),
}


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("way", ["alone", "in a pattern"])
@pytest.mark.parametrize("name", MESHES)
def test_a_gradient_without_all_its_corners_is_found(name: str, way: str) -> None:
    kind, whole, cut = MESHES[name]
    good, lost = (shading(f"{kind} {CORNERS}", data)[way] for data in (whole, cut))
    assert dark(good) > 1.5 * dark(lost)
    assert is_shown(good)
    assert not is_shown(lost)


@pytest.mark.covers("FR-22")
def test_a_grid_has_only_whole_rows() -> None:
    words = f"/ShadingType 5 /VerticesPerRow 2 {CORNERS}"
    assert is_shown(shading(words, ROWS)["alone"])
    assert not is_shown(shading(words, ROWS + ROWS[:3])["alone"])


@pytest.mark.covers("FR-22")
def test_a_gradient_that_a_page_draws_alone_is_unpacked() -> None:
    """In a pattern its content was unpacked, but not when the page draws it itself."""
    words = f"/ShadingType 4 /BitsPerFlag 8 {CORNERS} /Filter /FlateDecode"
    assert not is_shown(shading(words, b"TEST" * 9)["alone"])


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("places", [12, 16])
@pytest.mark.parametrize("bits", [2, 4, 8])
def test_the_pieces_with_curved_sides_are_counted(places: int, bits: int) -> None:
    """PDFium draws the last piece with what it has from the one before it."""
    kind = 6 if places == 12 else 7
    words = f"/ShadingType {kind} /BitsPerFlag {bits} {CORNERS}"
    data = patches(places)
    size = 1 + 2 * places + 4
    if bits < 8:  # the second piece then begins inside of a byte
        pieces = (data[1:size], data[size + 1 :])
        row = "".join(
            f"{at:0{bits}b}" + "".join(f"{one:08b}" for one in piece)
            for at, piece in enumerate(pieces)
        )
        data = int(row.ljust(-(-len(row) // 8) * 8, "0"), 2).to_bytes(-(-len(row) // 8))
    assert is_shown(shading(words, data)["alone"])
    for other in (data[:-1], data[:-8], data + b"\n", data[1:], b""):
        assert not is_shown(shading(words, other)["alone"])


def _is_good(words: str, data: bytes) -> bool:
    copy = PdfCopy(named(b"", "", {20: stream(data, words)}))
    try:
        pdf_data.check(copy, Ref(20), data)
    except Broken:
        return False
    return True


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("program", "good"),
    [
        (b"{ 1 exch sub }", True),
        (b"{dup .5 gt{pop 0}{-1.5 mul}ifelse} % TEST\n", True),
        (b"{ dup 0 lt { pop 0 } if }", True),
        (b"{ }", True),
        (b"{ 1 exch subx }", False),
        (b"{ 1 exch sub } }", False),
        (b"{ 1 } { 2 }", False),
        (b"1 { exch sub }", False),
        (b"{ { 1 } }x", False),
        (b"{ dup { 1 } ifelse }", False),
        (b"{ dup if }", False),
        (b"{ { 1 } pop }", False),
        (b"% TEST", False),
        (b"{" * 1_000 + b"}" * 1_000, False),
    ],
)
def test_the_words_of_a_program_are_known_and_in_order(program: bytes, good: bool) -> None:
    """PDFium takes an unknown word for a number."""
    assert _is_good(PROGRAM, program) == good


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("words", "needed"),
    [
        ("/Range [0 1] /Size [3] /BitsPerSample 12", 5),
        ("/Range [0 1 0 1 0 1] /Size [2 4] /BitsPerSample 16", 48),
    ],
)
def test_the_numbers_of_a_function_are_counted(words: str, needed: int) -> None:
    assert _is_good(f"/FunctionType 0 {words}", bytes(needed))
    assert _is_good(f"/FunctionType 0 {words}", bytes(needed + 9))
    assert not _is_good(f"/FunctionType 0 {words}", bytes(needed - 1))


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize("size", ["0", "9999999999 " * 50_000])
def test_a_function_with_a_hostile_size_ends(size: str) -> None:
    words = f"/FunctionType 0 /Range [0 1] /Size [{size}] /BitsPerSample 8"
    assert not _is_good(words, bytes(99))


@pytest.mark.covers("FR-22")
def test_a_map_of_letters_has_its_end() -> None:
    assert _is_good("/CMapName /TEST", b"begincmap endcmap end end")
    assert not _is_good("/CMapName /TEST", b"begincmap")


@pytest.mark.covers("FR-22")
def test_a_function_with_all_its_words_needs_no_content() -> None:
    assert is_shown(filled(POWER.replace(b"/C0 [0] /C1 [0.6]", b"/C0 [1] /C1 [0]")))
