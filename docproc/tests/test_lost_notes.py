"""T-DOC-18: a value, a tick or a note that PDFium leaves out or cuts makes its page one that is not shown."""

import pytest
from pypdfium2 import PdfDocument, PdfPage

from docproc import image_worker, lost_parts
from docproc.pdf_copy import Broken
from tests.pdfs import pdf, stream
from tests.test_lost_parts import is_shown

LOOK = stream(b"0 0 300 300 re f", "/Type /XObject /Subtype /Form /BBox [0 0 300 300]")
TICK = "/AP << /N << /Yes 11 0 R >> >>"
TYPED = "/FT /Tx /T (TEST) /DA (/F 60 Tf 0 g)"


def noted(note: str, field: int = 0, **lists: str) -> bytes:
    """A page with one note. "field" is the number of the field that the form of the file names."""
    form = f"/AcroForm << /Fields [{field} 0 R] /DR << /Font << /F 3 0 R >> >> >>" if field else ""
    objects = {
        1: f"<< /Type /Catalog /Pages 2 0 R {form} >>".encode(),
        11: LOOK,
        13: f"<< /Type /Annot /Rect [50 50 390 390] {note} >>".encode(),
        16: stream(b"1234567"),
        17: b"null",
    }
    objects |= {int(name[1:]): f"<< {words} >>".encode() for name, words in lists.items()}
    return pdf(b"", "/Annots [13 0 R]", objects)


def with_object(content: bytes, number: int, value: bytes) -> bytes:
    """One more object at the end, with a list of its own."""
    before = int(content[content.rindex(b"startxref") :].split()[1])
    place = len(content)
    content += b"%d 0 obj\n%s\nendobj\n" % (number, value)
    table = len(content)
    row = b"xref\n%d 1\n%010d 00000 n \n" % (number, place)
    words = b"<< /Size 99 /Root 1 0 R /Prev %d >>" % before
    return content + row + b"trailer\n%s\nstartxref\n%d\n%%%%EOF\n" % (words, table)


def dark_pixels(page: PdfPage) -> int:
    return sum(page.render(scale=0.5).to_pil().convert("L").histogram()[:128])


def drawn(content: bytes) -> tuple[int, bool]:
    """How many dark pixels PDFium draws, and if our look finds nothing. As in the worker."""
    document = PdfDocument(content)
    before = lost_parts.copy_of(document)
    document.init_forms()
    page = document[0]
    dark = dark_pixels(page)
    if image_worker._has_lost_field(document, page):
        # A field that the form does not name. The worker draws it like this.
        dark += dark_pixels(PdfDocument(image_worker._with_fields_as_notes(document))[0])
    try:
        lost_parts.check(document, 0, before)
    except Broken:
        return dark, False
    return dark, True


# --- Values. PDFium makes the look of a field that has none


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("more", ["", "/Ff 16777216"])  # the second one has a box for each letter
@pytest.mark.parametrize(
    ("value", "most", "good"),
    [
        ("(1234567)", "7", True),
        ("(1234567)", "0", True),
        ("(1234567)", "-1", True),
        ("<FEFF0031003200330034>", "4", True),
        ("(12\\)4)", "4", True),
        ("<31323334>", "4", True),
        ("(1234567)", "4", False),
        ("(1234567)", "4.5", False),
        ("<FEFF00310032003300340035>", "4", False),
        ("(12345)", "15 0 R", False),
    ],
)
def test_a_value_that_pdfium_cuts_is_found(value: str, most: str, more: str, good: bool) -> None:
    """A person would read "1234" in place of "1234567"."""
    words = f"/Subtype /Widget {TYPED} {more} /V {value}"
    content = noted(f"{words} /MaxLen {most}", 13).replace(b"15 0 R", b"4")
    dark, shown = drawn(content)

    assert dark > 0
    if not more:
        assert (dark == drawn(noted(words, 13))[0]) == good
    assert shown == good


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    "words", [f"{TYPED} /V (1234)", "/FT /Btn /Ff 65536 /T (TEST) /MK << /BG [0] >>"]
)
def test_without_a_form_pdfium_makes_no_look(words: str) -> None:
    """Files that somebody has split often have no form."""
    dark, shown = drawn(noted(f"/Subtype /Widget {words}", 13))
    assert dark > 0
    assert shown
    assert drawn(noted(f"/Subtype /Widget {words}")) == (0, False)
    assert drawn(noted(f"/Subtype /Widget {words} /AP << /N 11 0 R >>"))[1]


@pytest.mark.covers("FR-22")
def test_a_value_and_its_limit_can_be_in_the_list_above() -> None:
    for most, good in (("7", True), ("4", False)):
        above = f"{TYPED} /V (1234567) /MaxLen {most} /Kids [13 0 R]"
        assert drawn(noted("/Subtype /Widget /Parent 14 0 R", 14, o14=above))[1] == good


@pytest.mark.covers("FR-22")
def test_a_long_text_with_a_limit_is_not_sure() -> None:
    assert drawn(noted(f"/Subtype /Widget {TYPED} /V 16 0 R", 13))[1]
    assert not drawn(noted(f"/Subtype /Widget {TYPED} /V 16 0 R /MaxLen 9", 13))[1]


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("value", ["1234", "/1234", "-0.01", "true"])
def test_a_value_that_is_no_text_is_found(value: str) -> None:
    """PDFium makes an empty look for it."""
    good, shown = drawn(noted(f"/Subtype /Widget {TYPED} /V (1234)", 13))
    assert good > 0
    assert shown
    assert drawn(noted(f"/Subtype /Widget {TYPED} /V {value}", 13)) == (0, False)
    assert not drawn(noted(f"/Subtype /Widget {TYPED} /V [(1234) (5678)]", 13))[1]  # only the first


@pytest.mark.covers("FR-22")
def test_a_choice_can_be_a_list_of_texts_but_not_of_numbers() -> None:
    field = f"/Subtype /Widget {TYPED.replace('Tx', 'Ch')} /Opt [(TESTA) (TESTB)]"
    assert drawn(noted(f"{field} /V [(TESTA) (TESTB)]", 13))[1]
    assert drawn(noted(f"{field} /V (TESTA)", 13))[1]
    assert not drawn(noted(f"{field} /V [(TESTA) 1234]", 13))[1]


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("field", [0, 14])
def test_a_field_whose_list_above_is_missing_is_found(field: int) -> None:
    """The value was there."""
    assert drawn(noted("/Subtype /Widget /Parent 20 0 R", field)) == (0, False)


# --- Ticks


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("field", [0, 14])
@pytest.mark.parametrize(
    ("note", "ticked", "good"),
    [
        ("/Parent 14 0 R /AS /Yes", True, True),
        ("/Parent 15 0 R /AS /Yes", True, True),
        ("/Parent 15 0 R /AS /Off", False, True),
        ("/Parent 15 0 R", False, False),
        ("/Parent 15 0 R /AS 20 0 R", False, False),
    ],
)
def test_a_tick_whose_state_pdfium_does_not_find_is_found(
    field: int, note: str, ticked: bool, good: bool
) -> None:
    """The value is two lists above the box. PDFium does not look there."""
    dark, shown = drawn(
        noted(
            f"/Subtype /Widget {note} {TICK}",
            field,
            o14="/FT /Btn /T (TESTA) /V /Yes /Kids [15 0 R]",
            o15="/Parent 14 0 R /T (TESTB) /Kids [13 0 R]",
        )
    )

    assert (dark > 0) == ticked
    assert shown == good


@pytest.mark.covers("FR-22")
def test_a_state_that_is_missing_is_found_also_without_a_value() -> None:
    box = f"/Subtype /Widget /FT /Btn /T (TEST) {TICK}"
    assert drawn(noted(f"{box} /AS /Off", 13)) == (0, True)
    assert drawn(noted(f"{box} /AS 20 0 R", 13)) == (0, False)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("value", ["/Yes", "(Yes)"])
def test_a_ticked_box_without_a_state_is_not_sure(value: str) -> None:
    """PDFium draws it when the form of the file does not name the field, and else not."""
    box = f"/Subtype /Widget /FT /Btn /T (TEST) /V {value} {TICK}"
    dark, shown = drawn(noted(box))
    assert dark > 0
    assert not shown
    assert drawn(noted(box, 13)) == (0, False)
    assert drawn(noted(box.replace(value, "/Off"), 13)) == (0, True)


# --- Notes


@pytest.mark.covers("FR-22")
def test_a_field_with_the_bit_for_unknown_notes_is_found() -> None:
    """PDFium leaves out a field of the form. For other notes the bit does nothing."""
    words = f"/Subtype /Widget {TYPED} /V (1234) /AP << /N 11 0 R >>"
    assert drawn(noted(f"{words} /F 4", 13))[1]
    assert drawn(noted(f"{words} /F 5", 13)) == (0, False)
    dark, shown = drawn(noted("/Subtype /Stamp /AP << /N 11 0 R >> /F 5"))
    assert dark > 0
    assert shown


MADE = ["Circle", "Highlight", "Ink", "Square", "Squiggly", "StrikeOut", "Text", "Underline"]
LINES = "/InkList [[60 60 200 300 380 380]] /C [0 0 0] /BS << /W 20 >>"
AREA = "/QuadPoints [60 380 380 380 60 60 380 60]"


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("kind", MADE)
def test_pdfium_makes_no_look_for_a_note_with_an_empty_one(kind: str) -> None:
    """Somebody can have written a number with a pen."""
    note = f"/Subtype /{kind} {LINES} {AREA}"
    for look in ("", "/AP << >>", "/AP << /N null >>"):
        dark, shown = drawn(noted(f"{note} {look}"))
        assert dark > 0
        assert shown
    for look in ("<< >>", "<< /Off null /On 11 0 R >>"):
        assert drawn(noted(f"{note} /AP << /N {look} >>")) == (0, False)
        assert drawn(noted(f"{note} /AP << /N {look} >> /F 2")) == (0, True)  # hidden


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("kind", ["Redact", "Watermark", "Caret", "Stamp", "TEST"])
def test_a_note_for_which_pdfium_makes_no_look_is_found(kind: str) -> None:
    note = f"/Subtype /{kind} /OverlayText (1234) /DA (/F 60 Tf 0 g)"
    assert drawn(noted(note)) == (0, False)
    dark, shown = drawn(noted(f"{note} /AP << /N 11 0 R >>"))
    assert dark > 0
    assert shown


@pytest.mark.parametrize("kind", ["Link", "Popup", "FileAttachment", "Sound", "Movie", "Screen"])
def test_a_note_that_shows_nothing_of_the_paper_is_no_fault(kind: str) -> None:
    assert is_shown(noted(f"/Subtype /{kind}"))
    assert is_shown(noted(f"/Subtype /{kind} /AP << /N << >> >>"))
    assert is_shown(noted(f"/Subtype /{kind} /Parent 20 0 R"))  # the note of a window can be gone


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("words", ["/InkList 20 0 R", "/InkList [20 0 R]"])
def test_the_lines_of_a_pen_must_be_there(words: str) -> None:
    assert drawn(noted(f"/Subtype /Ink {words} /C [0 0 0] /BS << /W 20 >>")) == (0, False)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("place", ["", "/Rect 20 0 R"])
def test_a_note_without_a_place_is_found(place: str) -> None:
    content = noted("/Subtype /Stamp /AP << /N 11 0 R >>")
    assert is_shown(content)
    assert drawn(content.replace(b"/Rect [50 50 390 390]", place.encode())) == (0, False)


@pytest.mark.covers("FR-22")
def test_a_note_that_is_null_is_not_sure() -> None:
    """Somebody deleted it, or it is lost. Nobody can say which."""
    content = noted("/Subtype /Link")
    assert is_shown(content)
    assert not is_shown(content.replace(b"/Annots [13 0 R]", b"/Annots [17 0 R]"))


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("field", [0, 13])
def test_a_field_whose_kind_is_an_object_of_its_own_is_found(field: int) -> None:
    """The PDF rules allow it, and PDFium draws nothing."""
    words = f"/Subtype /Widget {TYPED} /V (1234) /AP << /N 11 0 R >>"
    good = noted(words, field)
    lost = noted(words.replace("/Widget", "18 0 R"), field)
    lost = with_object(lost, 18, b"/Widget")
    assert drawn(good)[0] > drawn(lost)[0] == 0
    assert drawn(good)[1]
    assert not drawn(lost)[1]


# PDFium puts an empty look in the place of a lost one when it reads the form.
@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("kind", ["/FT /Btn /Ff 65536", "/FT /Tx", "/FT /Sig"])
def test_a_field_whose_own_look_is_lost_is_found(kind: str) -> None:
    """A button can have a logo, and a signature a picture of the name. No value says it."""
    field = f"/Subtype /Widget /T (TEST) {kind}"
    dark, shown = drawn(noted(f"{field} /AP << /N 11 0 R >>", 13))
    assert dark > 0
    assert shown
    for look in ("20 0 R", "null", "7", "[11 0 R]", "11 0 R", "<< >>", "<< /D 11 0 R >>"):
        lost, shown = drawn(noted(f"{field} /AP {look}", 13))
        assert lost < dark
        assert not shown
    # Nobody can see that the word itself is gone (part 05, 6.3).
    assert drawn(noted(field, 13)) == (0, True)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("gone", ["/FT /Tx", "/T (TEST)", "/DA (/F 60 Tf 0 g)"])
def test_a_field_needs_what_pdfium_writes_its_value_with(gone: str) -> None:
    words = f"/Subtype /Widget {TYPED} /V (1234)"
    assert drawn(noted(words, 13))[1]
    assert not drawn(noted(words.replace(gone, ""), 13))[1]
