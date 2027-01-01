"""T-DOC-18: the tables of good shapes. Each part of a good file has one, and each kind of list."""

from collections.abc import Iterator
from typing import Any

import pytest
from pypdfium2 import PdfiumError

from docproc import pdf_shapes
from docproc.pdf_copy import Broken, PdfCopy, Ref, Value, read
from tests.good_files import FILES, POWER
from tests.good_words import ALL
from tests.pdfs import pages
from tests.test_good_shapes import GoodFile
from tests.test_lost_parts import is_shown

# These hold names that the file chose, or words that PDFium does not draw with. So they have no table.
WITHOUT_A_TABLE = set(
    b"/Root /AcroForm /DR /AP /N /CharProcs /Font /XObject /Pattern /Shading /ExtGState /Trans".split()
)


def _with_a_strange_word(value: Any, name: bytes) -> Iterator[tuple[bytes, Any]]:
    """The value again, each time with one more word in another place of it."""
    if isinstance(value, dict):
        if not {b"/TESTC", b"/DefaultGray"} & value.keys():  # the colour spaces of a page
            yield name, value | {b"/TEST": b"7"}
        for key, one in value.items():
            for where, new in _with_a_strange_word(one, key):
                yield where, value | {key: new}
    elif isinstance(value, list):
        for at, one in enumerate(value):
            for where, new in _with_a_strange_word(one, name):
                yield where, [*value[:at], new, *value[at + 1 :]]


def _is_needed(good: GoodFile, number: int) -> bool:
    """Nobody looks at an object that the page can lose."""
    try:
        return not is_shown(good.changed(number, b"null"))
    except PdfiumError:  # PDFium does not even open the file.
        return True


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("name", ALL)
def test_a_strange_word_is_found_in_each_part_of_a_page(name: str) -> None:
    good = GoodFile(ALL[name])
    missed = []
    for number, value in good.values.items():
        if not _is_needed(good, number):
            continue
        for where, changed in _with_a_strange_word(value, good.names[number]):
            # The look of a field is a stream, but a list of looks is not.
            is_free = where in WITHOUT_A_TABLE and not (where == b"/N" and good.has_content(number))
            if not is_free and is_shown(good.changed(number, changed)):
                missed.append(f"{number} {where.decode()}")
    if missed:
        pytest.fail("not found: " + "; ".join(missed))


def _is_good(text: bytes, shape: str) -> bool:
    try:
        pdf_shapes.check(PdfCopy(pages(1)), read(text, 0)[0], shape)
    except Broken:
        return False
    return True


LINE = b"/ShadingType 2 /Coords [0 0 9 9] /Function " + POWER
TWO = b"<< /FunctionType 2 /Domain [0 1] /C0 [0 0] /C1 [1 1] /N 1 >>"
JOINED = b"<< /FunctionType 3 /Domain [0 1] /Functions [%s %s] /Bounds [0.5] /Encode [0 1 0 1] >>"
LISTS: list[tuple[str, bytes, bytes]] = [
    ("box", b"[0 0 9 9]", b"[0 0 9]"),
    ("matrix", b"[1 0 0 1 0 0]", b"[1 0 0 1 0]"),
    ("names", b"[/TEST]", b"[7]"),
    ("options", b"[(A) [(B) (C)]]", b"[(A) [(B)]]"),
    ("indexed", b"[/Indexed /DeviceRGB 1 (123456)]", b"[/Indexed /DeviceRGB 1 (12345)]"),
    ("indexed", b"[/Indexed /DeviceGray 1 (\\(2)]", b"[/Indexed /DeviceGray 1 (\\()]"),
    ("indexed", b"[/Indexed /DeviceGray 0 <00>]", b"[/Indexed /Pattern 0 <00>]"),
    (
        "ink",
        b"[/Separation /TEST /DeviceGray %s]" % POWER,
        b"[/Separation /TEST /Pattern %s]" % POWER,
    ),
    (
        "ink",
        b"[/Separation /TEST /DeviceGray %s]" % POWER,
        b"[/Separation /TEST [/Indexed /DeviceGray 1 <00ff>] %s]" % POWER,
    ),
    ("dash", b"[[3 1] 0]", b"[[3 1]]"),
    ("dash", b"[[3 1] 0]", b"[3 1]"),
    ("ends", b"[true false]", b"[true]"),
    ("border", b"[0 0 1]", b"[0 0]"),
    ("border4", b"[0 0 1 [3]]", b"[0 0 1 3]"),
    ("filters", b"[/ASCII85Decode /FlateDecode]", b"[/ASCII85Decode /TEST]"),
    ("packings", b"[null << /Predictor 1 >>]", b"[7 << /Predictor 1 >>]"),
    ("contents", b"[]", b"[7]"),
    ("modes", b"[/Multiply /Normal]", b"[/Multiply /TEST]"),
    ("functions", b"[" + POWER + b"]", b"[7]"),
    ("changes", b"[49 /seven]", b"[/seven]"),
    ("widths", b"[1 [500] 2 3 500]", b"[1 [500] 2 3]"),
    ("heights", b"[1 [9 9 9] 2 3 9 9 9]", b"[1 [9 9 9] 2 3]"),
    ("heights", b"[1 [9 9 9]]", b"[1 [/TEST]]"),
    ("heights", b"[1 [9 9 9]]", b"[1 [9 9]]"),
    ("nine", b"[1 0 0 0 1 0 0 0 1]", b"[1 0 0 0 1 0 0 0]"),
    ("transfers", b"[%s]" % b" ".join([POWER] * 4), b"[%s]" % b" ".join([POWER] * 3)),
    ("marks", b"<< /R 90 /BG [1 1 1] >>", b"<< /R 90 /BG [1 1] >>"),
    ("marks", b"<< /R 90 >>", b"<< /R 45 >>"),
    ("field", b"<< /DA (/TEST 9 Tf) >>", b"<< /DA /TEST >>"),
    ("fit", b"<< /SW /A /A [0.5 0.5] >>", b"<< /SW /A /A [0.5] >>"),
    ("pairs", b"[0 1 0 1]", b"[0 1 0]"),
    ("indexed", b"[/Indexed /DeviceGray 1 <00FF>]", b"[/Indexed /DeviceGray 1]"),
    ("pattern2", b"[/Pattern /DeviceRGB]", b"[/Pattern /TEST]"),
    # The PDF rules forbid these two, and PDFium draws nothing with them.
    (
        pdf_shapes.SPACE,
        b"[/Indexed /DeviceGray 1 <00ff>]",
        b"[/Indexed [/Indexed /DeviceGray 1 <00ff>] 1 <0001>]",
    ),
    (
        pdf_shapes.SPACE,
        b"[/Pattern [/Indexed /DeviceGray 1 <00ff>]]",
        b"[/Pattern [/Pattern]]",
    ),
    ("pattern2", b"[/Pattern [/DeviceGray]]", b"[/Pattern /Pattern]"),
    ("pens", b"[[1 2]]", b"[]"),
    ("gray1", b"[/DeviceGray]", b"[/DeviceRGB]"),
    # A function gives as many numbers as the colour has, and takes as many as there are inks.
    (
        pdf_shapes.SPACE,
        b"[/Separation /TEST /DeviceGray %s]" % POWER,
        b"[/Separation /TEST /DeviceRGB %s]" % POWER,
    ),
    (
        pdf_shapes.SPACE,
        b"[/DeviceN [/TEST] /DeviceGray %s]" % POWER,
        b"[/DeviceN [/TEST /TEST] /DeviceGray %s]" % POWER,
    ),
    (
        pdf_shapes.SHADING,
        b"<< /ColorSpace /DeviceGray %s >>" % LINE,
        b"<< /ColorSpace /DeviceRGB %s >>" % LINE,
    ),
    # One function for all colours, or one for each. PDFium draws nothing with a table of colours.
    (
        pdf_shapes.SHADING,
        b"<< /ColorSpace /DeviceRGB %s >>" % LINE.replace(POWER, b"[%s]" % b" ".join([POWER] * 3)),
        b"<< /ColorSpace /DeviceRGB %s >>" % LINE.replace(POWER, b"[%s %s]" % (POWER, TWO)),
    ),
    (
        pdf_shapes.SHADING,
        b"<< /ColorSpace /DeviceGray %s >>" % LINE,
        b"<< /ColorSpace [/Indexed /DeviceGray 1 <00ff>] %s >>" % LINE,
    ),
    (
        pdf_shapes.SHADING,
        b"<< /ColorSpace /DeviceGray %s >>" % LINE,
        b"<< /ColorSpace /DeviceGray %s >>"
        % LINE.replace(b"/ShadingType 2 /Coords [0 0 9 9]", b"/ShadingType 1"),
    ),
    ("power", POWER, POWER.replace(b">>", b"/Range [0 1 0 1] >>")),
    (
        "joined",
        JOINED % (POWER, POWER),
        JOINED % (POWER, TWO),
    ),
]


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(("shape", "good", "bad"), LISTS)
def test_each_kind_of_list_has_its_length_its_order_and_its_kinds(
    shape: str, good: bytes, bad: bytes
) -> None:
    assert _is_good(good, shape)
    assert not _is_good(bad, shape)


@pytest.mark.covers("FR-22")
def test_the_limits_of_a_gradient_between_corners_are_counted() -> None:
    """Two places and the colour have two limits each."""
    content = FILES["colours between corners, alone"]
    assert is_shown(content)
    assert not is_shown(content.replace(b"/Decode [0 595 0 842 0 1]", b"/Decode [0 595 0 842    ]"))


@pytest.mark.covers("FR-22")
def test_words_alone_are_no_stream() -> None:
    assert not _is_good(b"<< /Length 0 >>", "data")
    assert not _is_good(b"<< /Length 0 >>", "letter")


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("number", [3, 98])
def test_an_object_that_is_null_or_missing_is_broken(number: int) -> None:
    content = pages(1).replace(b"<< /Type /Page /Parent 2 0 R  >>", b"null".ljust(32))
    with pytest.raises(Broken):
        PdfCopy(content).get(Ref(number))
    value: Value = PdfCopy(content).get(Ref(2))
    assert isinstance(value, dict)
