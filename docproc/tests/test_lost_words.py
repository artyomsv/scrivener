"""T-DOC-18: a word that PDFium reads in another way than the file means, or does not read at all.

Each test first shows that PDFium draws another page than the good one.
"""

import pytest
from pypdfium2 import PdfDocument

from docproc import lost_parts, pdf_shapes
from docproc.pdf_copy import Broken, PdfCopy, Value
from tests.good_files import FULL
from tests.good_words import ALL, WORDS, covered, fields, in_state, paper
from tests.pdfs import stream
from tests.test_load_sheet import COMPOSED, PACKED, written
from tests.test_lost_parts import is_shown

WHITE = "/WhitePoint [0.95 1 1.08]"
MIX = "/Matrix [0.41 0.21 0.02 0.36 0.72 0.12 0.18 0.07 0.95]"
TURN = stream(b"{ 1 exch sub }", "/FunctionType 4 /Domain [0 1] /Range [0 1]")
TWO_IN = stream(b"{ pop }", "/FunctionType 4 /Domain [0 1 0 1] /Range [0 1]")
TWO_OUT = stream(b"{ dup }", "/FunctionType 4 /Domain [0 1] /Range [0 1 0 1]")


def seen(content: bytes) -> tuple[bytes, bool]:
    """The page as PDFium draws it, and if our look finds nothing. As in the worker."""
    document = PdfDocument(content)
    before = lost_parts.copy_of(document)
    document.init_forms()
    picture = document[0].render(scale=0.5).to_pil().tobytes()
    try:
        lost_parts.check(document, 0, before)
    except Broken:
        return picture, False
    return picture, True


def check(good: bytes, *lost: bytes) -> None:
    whole, is_good = seen(good)
    assert is_good
    for one in lost:
        picture, is_good = seen(one)
        assert picture != whole
        assert not is_good


# --- Lists with a wrong length


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("cut", ["/Matrix [0.41 0.21 0.02]", "/Matrix []", MIX[:-6] + "]"])
def test_a_measured_colour_needs_its_whole_mix(cut: str) -> None:
    """White paper gets black, and nobody can read what stands on it."""
    page = paper(b"1 1 1", f"[/CalRGB << {WHITE} {MIX} >>]")
    check(page, page.replace(MIX.encode(), cut.encode().ljust(len(MIX))))


@pytest.mark.covers("FR-22")
def test_a_measured_colour_has_a_tone_for_each_number() -> None:
    def page(tone: str) -> bytes:
        return paper(b"0.4 0.4 0.4", f"[/CalRGB << {WHITE} {MIX} /Gamma {tone} >>]")

    check(page("[2.2 2.2 2.2]"), page("2.2"))
    grey = paper(b"0.4", f"[/CalGray << {WHITE} /Gamma [2.2 2.2 2.2] >>]")
    assert not is_shown(grey)


@pytest.mark.covers("FR-22")
def test_the_colour_behind_a_mask_has_as_many_numbers_as_its_group() -> None:
    """A whole line of the page is gone."""
    good = covered("/DeviceRGB", "/BC [1 1 1]")
    check(good, *(covered("/DeviceRGB", f"/BC {one}") for one in ("[1]", "[]", "[1 1]")))
    check(good, good.replace(b"/CS /DeviceRGB", b"/Type    /Group"))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("space", "colour"),
    [
        (f"[/Lab << {WHITE} >>]", "100 0 0"),
        ("[/Indexed /DeviceGray 1 <00ff>]", "1"),
        (
            "[/Separation /TEST /DeviceGray"
            " << /FunctionType 2 /Domain [0 1] /C0 [1] /C1 [0] /N 1 >>]",
            "0",
        ),
    ],
    ids=["Lab", "table", "ink"],
)
def test_pdfium_takes_black_for_a_colour_of_another_kind_behind_a_mask(
    space: str, colour: str
) -> None:
    """All three are white."""
    check(covered("/DeviceRGB", "/BC [1 1 1]"), covered(space, f"/BC [{colour}]"))


@pytest.mark.covers("FR-22")
def test_a_mask_is_changed_by_a_function_with_one_number() -> None:
    def page(function: bytes) -> bytes:
        return covered("/DeviceRGB", "/BC [0.9 0.9 0.9] /TR 21 0 R").replace(TURN, function)

    check(page(TURN), page(TWO_IN))
    assert not is_shown(page(TWO_OUT))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("name", ["TR", "TR2"])
def test_a_state_changes_each_colour_by_a_function_with_one_number(name: str) -> None:
    def page(words: str) -> bytes:
        objects = {21: TURN, 22: TWO_IN, 23: TWO_OUT}
        return in_state(f"/{name} {words}", b"0.1 g " + FULL, objects)

    one = "21 0 R"
    check(page(one), page("22 0 R"), page(f"[{one}]"), page(f"[{one} {one}]"))
    check(page(f"[{one} {one} {one} {one}]"), page("[22 0 R 22 0 R 22 0 R 22 0 R]"))
    for at in range(4):  # one wrong function of four
        four = [one] * 4
        four[at] = "22 0 R"
        assert not is_shown(page(f"[{' '.join(four)}]"))
    assert not is_shown(page("23 0 R"))
    assert not is_shown(page(f"[{one} {one} {one}]"))  # the fourth one is lost


@pytest.mark.covers("FR-22")
def test_the_colour_that_is_mixed_into_a_picture_has_all_its_numbers() -> None:
    page = WORDS["colours that are mixed already"]
    check(page, *(page.replace(b"[0 0 0]", one) for one in (b"[0 0]  ", b"[0]    ", b"[]     ")))


@pytest.mark.covers("FR-22")
def test_the_colour_around_a_gradient_has_all_its_numbers() -> None:
    page = WORDS["gradient in three colours"]
    check(
        page, *(page.replace(b"[0.5 0.2 0.2]", one) for one in (b"[0.5 0.2]    ", b"[]           "))
    )


@pytest.mark.covers("FR-22")
def test_a_letter_in_a_line_from_top_to_bottom_has_three_numbers() -> None:
    def page(sizes: str) -> bytes:
        kind = COMPOSED.replace("Identity-H", "Identity-V")
        return written(kind, PACKED, f"/CIDToGIDMap /Identity /W2 [3 [{sizes}]]")

    check(page("-500 300 800 -600 300 800"), page("-500 300 800 -600"), page("-500"))


@pytest.mark.covers("FR-22")
def test_the_ends_of_a_gradient_stand_in_their_list() -> None:
    """PDFium does not follow a reference to a "true"."""
    page = WORDS["gradient in a frame, along a line"]
    lost = page.replace(b"[true false]", b"[24 0 R 25 0 R]")
    assert seen(lost)[0] != seen(page)[0]
    assert not is_shown(lost)


@pytest.mark.covers("FR-22")
def test_tiles_without_a_colour_get_one_of_a_named_kind() -> None:
    page = WORDS["tiles without a colour"]
    check(page, page.replace(b"[/Pattern /DeviceRGB]", b"[/Pattern           ]"))


# --- The letters of a font


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "name", ["font with two bytes and no file", "font whose letters have other names"]
)
def test_pdfium_chooses_letters_with_the_map_to_unicode(name: str) -> None:
    """The font does not say which letters it has. Then this map does."""
    page = WORDS[name]
    here = b"/ToUnicode 15 0 R"
    lost = [page.replace(here, one) for one in (b"/ToUnicode null  ", b"/ToUnicode 99 0 R")]
    check(page, *lost, page.replace(b"endbfrange endcmap", b"").replace(b"beginbfrange", b""))


@pytest.mark.covers("FR-22")
def test_a_name_in_place_of_a_map_counts_only_with_the_file_of_the_font() -> None:
    """Many programs write it. PDFium does not read it, and needs it only without a file."""
    for file, good in ((PACKED, True), (None, False)):
        names = "/FontFile2 12 0 R" if good else ""
        page = written(f"{COMPOSED} /ToUnicode /Identity-H", file, names=names)
        assert is_shown(page.replace(b"/AAAAAA+TEST", b"/Arial")) == good


# --- Fields. PDFium makes the look of one that has none


@pytest.mark.covers("FR-22")
def test_the_colours_and_the_turn_of_a_field_must_be_there() -> None:
    """White letters on black get white letters on white."""
    white = "/FT /Tx /V (1234) /DA (/F 40 Tf 1 g)"
    check(
        fields(f"{white} /MK << /BG [0 0 0] >>"),
        *(
            fields(f"{white} /MK {one}")
            for one in ("null", "99 0 R", "<< /BG 99 0 R >>", "<< /BG null >>", "<< /BG [0 0] >>")
        ),
    )
    turned = "/FT /Tx /V (1234) /MK << /R"
    check(fields(f"{turned} 90 >>"), fields(f"{turned} 99 0 R >>"), fields(f"{turned} /TEST >>"))
    assert not is_shown(fields(f"{turned} 45 >>"))


@pytest.mark.covers("FR-22")
def test_the_first_line_of_a_list_must_be_there() -> None:
    words = "/FT /Ch /Opt [(1111) (2222) (3333)] /TI"
    check(fields(f"{words} 1"), *(fields(f"{words} {one}") for one in ("null", "99 0 R", "/TEST")))


@pytest.mark.covers("FR-22")
def test_an_open_list_shows_only_a_value_that_it_has() -> None:
    def page(words: str) -> bytes:
        return fields(f"/FT /Ch /V (2222) {words}")

    good = page("/Opt [(1111) (2222)]")
    check(good, page(""), page("/Opt [(1111)]"), page("/Opt []"))
    assert seen(page("/Opt [(1111) <FEFF0032003200320032>]"))[1]
    assert seen(page("/Opt [[(2222) (TEST)]]"))[1]
    assert seen(page("/Ff 131072 /Opt [(1111)]"))[1]  # a closed one shows each value


@pytest.mark.covers("FR-22")
def test_the_form_says_how_to_write_a_value() -> None:
    """The field has no "/DA" of its own. Without it PDFium takes another size."""
    good = "/DA (/F 40 Tf 0 g)"
    field = "/FT /Tx /V (1234)"
    lost = ["null", "99 0 R", "7", "[(/F 40 Tf 0 g)]", "()", "(0 g)"]
    check(fields(field), *(fields(field, form_words=f"/DA {one}") for one in lost))
    check(
        fields(f"{field} {good}", form_words=""),
        *(fields(f"{field} /DA {one}", form_words="") for one in lost),
    )
    assert not is_shown(fields(field, form_words=""))


@pytest.mark.covers("FR-22")
def test_the_font_of_a_value_must_be_there() -> None:
    page = fields("/FT /Tx /V (1234)", font="Courier")
    names = b"/DR << /Font << /F 3 0 R >> >>"
    lost = (b"/F null", b"/F 99 0 R", b"/TEST 3 0 R", b"")
    check(page, *(page.replace(names, b"/DR << /Font << %s >> >>" % one) for one in lost))


@pytest.mark.covers("FR-22")
def test_a_value_in_helvetica_needs_no_list() -> None:
    """Some programs only write its name. PDFium takes the right font."""
    value = "/FT /Tx /V (1234) /DA"
    for name in ("Helv", "Helvetica"):
        picture, is_good = seen(fields(f"{value} (/{name} 40 Tf 0 g)", font="Courier"))
        assert picture == seen(fields(f"{value} (/F 40 Tf 0 g)"))[0]
        assert is_good


@pytest.mark.covers("FR-22")
def test_a_button_with_a_text_needs_its_name() -> None:
    page = fields("/FT /Btn /Ff 65536 /MK << /CA (TEST) >>")
    check(page, page.replace(b"/T (TEST40)", b""), page.replace(b"(TEST40)", b"()"))


# --- The made files


def _words_of(content: bytes, monkeypatch: pytest.MonkeyPatch) -> set[tuple[str, str]]:
    """Each word that the check reads in this file, with its table."""
    found: set[tuple[str, str]] = set()
    look = pdf_shapes._in_table

    def watched(copy: PdfCopy, words: dict[bytes, Value], name: str) -> object:
        inner = look(copy, words, name)
        if inner is not None:
            found.update((name, key[1:].decode()) for key in words)
        return inner

    monkeypatch.setattr(pdf_shapes, "_in_table", watched)
    assert seen(content)[1]
    monkeypatch.setattr(pdf_shapes, "_in_table", look)
    return found


# The same code looks at each of the three kinds of file.
NO_FILE_HAS = {("look", "FontFile"), ("look", "FontFile3"), ("data", "Subtype")}


@pytest.mark.covers("FR-22")
def test_the_made_files_have_each_word_of_each_table(monkeypatch: pytest.MonkeyPatch) -> None:
    """A word that no file has is one that the test of all changes never changes."""
    found = set().union(*(_words_of(one, monkeypatch) for one in ALL.values()))
    # Each dictionary can have "/Type", and each stream the words for its packing.
    packing = {"Length", "Filter", "DecodeParms", "DL"}
    known = {
        (name, key[1:].decode())
        for name, table in pdf_shapes._ROWS.items()
        for key, shape in table.rows.items()
        if shape != "any"
        and key != b"/Type"
        and not (table.is_stream and key[1:].decode() in packing)
    }
    assert known - found == NO_FILE_HAS
