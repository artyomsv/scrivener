"""Draws a page whose only fault is a small broken picture (part 05, section 6.3).

A letter with a broken logo is still a good letter. So each broken picture gets a grey one in its
place, and PDFium draws it: turned, cut, in a form or a pattern, and behind what stands on it.
Then the page is drawn once more with white ones. Where the two pages differ there was a broken
picture, so nobody must calculate its place.
"""

from collections.abc import Callable, Iterable, Sequence
from functools import reduce

from PIL import Image, ImageChops
from pypdfium2 import PdfDocument

from docproc import lost_parts
from docproc.pdf_copy import Broken, PdfCopy, Ref, written

MAX_PERCENT = 5  # L87: the part of the page that all broken pictures cover together
# This grey has a contrast of 4.5 to white and to black, so a person sees it on each paper.
GREY, _WHITE = 118, 255
# A page can put another colour in place of a "/DeviceGray", but never of this one.
_SPACE = b"[/CalGray << /WhitePoint [0.9505 1 1.089] >>]"
# PDFium can round a colour.
_NEAR = 2


def joined(drawings: Sequence[Image.Image]) -> Image.Image:
    """One picture of all drawings of a page. Of each pixel the darkest one counts."""
    return reduce(ImageChops.darker, drawings)


def draw(
    before: PdfCopy,
    broken: Iterable[Ref],
    page: int,
    drawings_of: Callable[[PdfDocument], Sequence[Image.Image]],
) -> Image.Image:
    """The page with a grey box for each broken picture. Pages count from 0.

    Broken: the boxes cover too much, nobody would see them, or the page has one more fault. "before"
    is a copy of the file from before PDFium reads its form.
    """
    broken = sorted(broken)
    with PdfDocument(_with_boxes(before, broken, GREY)) as document:
        copy = lost_parts.copy_of(document)
        document.init_forms()
        if lost_parts.check(document, page, copy):
            raise Broken
        del copy
        grey = drawings_of(document)
    with PdfDocument(_with_boxes(before, broken, _WHITE)) as document:
        document.init_forms()
        white = drawings_of(document)
    picture = joined(grey)
    _check_area(grey, white, ImageChops.difference(picture, joined(white)))
    return picture


def _check_area(
    grey: Sequence[Image.Image], white: Sequence[Image.Image], shown: Image.Image
) -> None:
    """Each pixel that is not the same counts, also at the edge of a box. So no box is too small.

    We look at each drawing alone. "shown" is the difference of the joined ones. There a dark ground
    of one drawing hides a box of the other one, but the dark parts of the real picture would show.
    """
    drawn = reduce(ImageChops.lighter, map(ImageChops.difference, grey, white))
    covered = sum(_steps(drawn)[1:])
    whole = _WHITE - GREY
    clear = sum(_steps(shown)[whole - _NEAR : whole + _NEAR + 1])
    if covered * 100 > MAX_PERCENT * shown.width * shown.height:
        raise Broken
    if any(_steps(ImageChops.subtract(drawn, shown))[_NEAR + 1 :]):
        raise Broken
    # Outside of the page, behind another part or nearly see-through: a person would not see it.
    if not covered or clear * 2 < covered:
        raise Broken


def _steps(difference: Image.Image) -> list[int]:
    """How many pixels have each difference. The colour with the largest one counts."""
    return reduce(ImageChops.lighter, difference.split()).histogram()


def _with_boxes(copy: PdfCopy, broken: list[Ref], grey: int) -> bytes:
    """The file with one pixel of this grey in place of each broken picture."""
    words = b"/Type /XObject /Subtype /Image /Width 1 /Height 1 /BitsPerComponent 8"
    words += b" /ColorSpace %s /Length 1" % _SPACE
    box = b"<< %s >>\nstream\n%c\nendstream" % (words, grey)
    file = bytearray(copy.content + b"\n")
    rows = b""
    for number in broken:
        rows += b"%d 1\n%010d 00000 n \n" % (number, len(file))
        file += b"%d 0 obj\n%s\nendobj\n" % (number, box)
    table = len(file)
    end = copy.end | {b"/Size": b"%d" % copy.free, b"/Prev": b"%d" % copy.table}
    file += b"xref\n%strailer\n%s\nstartxref\n%d\n%%%%EOF\n" % (rows, written(end), table)
    return bytes(file)
