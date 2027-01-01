"""Finds what a page of a PDF should show, but PDFium leaves out without a word (part 05, 6.3).

A scan would then look like a white page, and nobody could see that the paper is not shown. PDFium
writes a copy of the file, and this follows the names that the page really uses: its content, forms,
notes, patterns, masks, fonts and drawn letters. Each must have one of the good shapes of
pdf_shapes. load_sheet then looks at each picture and font.
"""

import io
import re
from collections import Counter, defaultdict
from collections.abc import Iterator
from typing import NamedTuple

from pypdfium2 import PdfDocument
from pypdfium2 import raw as pdfium

from docproc import load_sheet, lost_notes, pdf_copy, pdf_data, pdf_shapes
from docproc.pdf_copy import Broken, PdfCopy, Ref, Value, names_in, written

MAX_PARTS = 20_000
# PDFium draws no form that is deeper than this, and says nothing.
MAX_DEPTH = 40
_FROM_ABOVE = (b"/Resources", b"/MediaBox", b"/CropBox", b"/Rotate")
_DRAWN = {b"/Font", b"/XObject", b"/Pattern", b"/Shading", b"/ExtGState", b"/ColorSpace"}
_FONT_FILES = (b"/FontFile", b"/FontFile2", b"/FontFile3")
# These colours need no list. A list can put others in place of the first three.
_COLOURS = frozenset([b"/DeviceGray", b"/DeviceRGB", b"/DeviceCMYK", b"/Pattern"])
_IN_PLACE = {b"/DefaultGray": 1, b"/DefaultRGB": 3, b"/DefaultCMYK": 4}
# Each reader has these fonts. So they need no widths and no file.
_STANDARD = re.compile(
    rb"/(Helvetica|Courier|Arial|CourierNew|TimesNewRoman)([-,](Bold)?(Oblique|Italic)?)?"
    rb"|/(Arial|CourierNew|TimesNewRoman)PS(MT|-(Bold)?(Italic)?MT)|/ArialMT"
    rb"|/Times-(Roman|Bold|Italic|BoldItalic)|/Symbol|/ZapfDingbats"
)
# A program writes this in front of the name when it brings only the letters that the page needs.
_PART_OF_FONT = re.compile(rb"/[A-Z]{6}\+.*", re.DOTALL)
# In these modes and with these words a pixel that is the same for a grey and a white picture is the
# same for each other one. So grey_box can see the whole place of a picture.
_PLAIN_MODES = frozenset([b"/Normal", b"/Compatible", b"/Multiply"])
_NO_CHANGE = (b"/Identity", b"/Default")
_OWN_LETTERS = 4  # the bit of a font whose signs are no usual letters


def copy_of(document: PdfDocument) -> PdfCopy:
    file = io.BytesIO()
    document.save(file, flags=pdfium.FPDF_REMOVE_SECURITY)
    return PdfCopy(file.getvalue())


def check(document: PdfDocument, page: int, before: PdfCopy | None = None) -> set[Ref]:
    """Gives the pictures of this page that are broken. Pages count from 0.

    Broken: another part would be missing, or nobody could say how much of the page such a picture
    covers. grey_box takes care of the pictures.

    "before" is a copy from the time before PDFium reads the form, when somebody lets it do this.
    """
    copy = copy_of(document)
    parts = _Parts(copy, page, len(document))
    if before is not None:
        lost_notes.check_before(before, parts.page)
    broken = parts.with_owners(load_sheet.check(copy, list(parts.pictures), parts.fonts))
    if broken:
        if broken & parts.without_box or parts.changes_colours:
            raise Broken
        return broken  # grey_box calls this again for the page with its boxes.
    # A picture that is written into the content has no object, so it is not on the test page.
    if parts.has_inner_pictures and load_sheet.has_lost_picture(document[page]):
        raise Broken
    return broken


class _Lists(NamedTuple):
    """The names that a part can use: those of its own, and for a kind without a list those of the page.

    Not "is_plain": a grey box in this part would not be a grey box on the page.
    """

    own: Value
    page: Value
    is_plain: bool = True


class _Parts:
    """Follows the page without recursion. "pictures" holds each picture once, also the masks.

    "without_box" has those that a mask, a letter or a tile without a colour draws. "changes_colours":
    a state of the page can make a grey box look like a white one. "fonts" has each font as a PDF
    writes it, and says if it names a file with its letters.
    """

    def __init__(self, copy: PdfCopy, page: int, pages: int) -> None:
        self.pictures: dict[Ref, None] = {}
        self.without_box: set[Ref] = set()
        self.changes_colours = False
        self.fonts: dict[bytes, bool] = {}
        self.has_inner_pictures = False
        self._copy = copy
        self._room = pdf_copy.MAX_CONTENT
        self._owners: dict[Ref, list[Ref]] = defaultdict(list)  # of a mask
        self._seen: dict[tuple[int, int, int, bool], int] = {}
        self._todo: list[tuple[bytes, _Lists, int]] = []
        self.page, words = self._leaf(page, pages)
        self._page(words)
        for _ in range(MAX_PARTS):
            if not self._todo:
                return
            self._follow(*self._todo.pop())
        raise Broken

    def with_owners(self, pictures: set[Ref]) -> set[Ref]:
        """Also each picture whose mask is one of them: nobody knows which part of it shows."""
        found, todo = set(pictures), list(pictures)
        while todo:
            new = set(self._owners.get(todo.pop(), [])) - found
            found |= new
            todo += new
        return found

    def _leaf(self, page: int, pages: int) -> tuple[Ref, dict[bytes, Value]]:
        """The page, with what it has from the lists above it. The nearest one counts.

        PDFium goes up from the page, and we come down to it. Both ways must be the same. And PDFium
        believes each list how many pages it has. Else this would be another page.
        """
        found: list[tuple[Ref, ...]] = []
        counts: Counter[Ref] = Counter()
        todo: list[tuple[Value, tuple[Ref, ...]]] = [
            (self._copy.words(self._copy.end.get(b"/Root")).get(b"/Pages"), ())
        ]
        for _ in range(MAX_PARTS + pages):
            if not todo:
                break
            one, above = todo.pop()
            words = self._copy.words(one)
            parent = above[-1] if above else None
            if (
                not isinstance(one, Ref)
                or words.get(b"/Parent") != parent
                or len(above) > MAX_DEPTH
            ):
                raise Broken
            if b"/Kids" in words:
                self._check(one, "pages")
                kids = self._copy.items(words[b"/Kids"])
                todo += [(kid, (*above, one)) for kid in reversed(kids)]
            else:
                found.append((*above, one))
                counts.update(above)
        levels = [self._copy.words(one) for one in found[page]] if len(found) == pages else []
        if todo or not levels:
            raise Broken
        if any(
            self._copy.number(self._copy.words(one)[b"/Count"]) != counts[one] for one in counts
        ):
            raise Broken
        from_above = {key: one[key] for one in levels for key in _FROM_ABOVE if key in one}
        return found[page][-1], levels[-1] | from_above

    def _check(self, value: Value, shape: str) -> None:
        """Also unpacks what is inside: a file of a font, a map, a function."""
        for one in pdf_shapes.check(self._copy, value, shape):
            pdf_data.check(self._copy, one, self._content(one))

    def _page(self, words: dict[bytes, Value]) -> None:
        self._check(words, "page")
        lists = _Lists(words.get(b"/Resources"), words.get(b"/Resources"))
        # A page that is really empty names nothing. So here the content is lost.
        contents = self._copy.items(words.get(b"/Contents"))
        if not contents and _DRAWN & self._copy.words(words.get(b"/Resources")).keys():
            raise Broken
        content = b"\n".join(map(self._content, contents))
        self._todo.append((content, lists, 0))
        for note in self._copy.items(words.get(b"/Annots")):
            self._check(note, "note")
            self._see_state(note)
            look, font = lost_notes.look_of(self._copy, self._copy.words(note))
            if font is not None:
                self._font(font, lists, 0)
            if look is not None:
                self._part(look, "form", lists, 0)

    def _content(self, value: Value) -> bytes:
        content = self._copy.unpacked(value, self._room)
        self._room -= len(content)
        return content

    def _part(self, value: Value, shape: str, lists: _Lists, depth: int) -> None:
        """A form, a pattern or a letter: it has content and can have resources of its own.

        Without them its names are in the list of the part that draws it. So it can be good in one
        place and lost in another one, and also when it is deeper.
        """
        self._check(value, shape)
        if not isinstance(value, Ref) or depth > MAX_DEPTH:
            raise Broken
        lists = _Lists(self._copy.words(value).get(b"/Resources", lists.own), *lists[1:])
        place = (value, _number(lists.own), _number(lists.page), lists.is_plain)
        if self._seen.get(place, -1) >= depth:
            return
        self._seen[place] = depth
        self._todo.append((self._content(value), lists, depth))

    def _follow(self, content: bytes, lists: _Lists, depth: int) -> None:
        names, drawn = names_in(content)
        self.has_inner_pictures |= all(word in content for word in (b"BI", b"ID", b"EI"))
        for names_of in {_number(one): one for one in lists[:2] if one is not None}.values():
            self._check(names_of, "lists")
        own, page = self._copy.words(lists.own), self._copy.words(lists.page)
        # No content says these names. PDFium takes those of the page for a picture, also in a form.
        spaces = [self._copy.words(one.get(b"/ColorSpace")) for one in (own, page)]
        others = [(name, one[name]) for one in spaces for name in _IN_PLACE.keys() & one.keys()]
        for name, space in others:
            self._check(space, pdf_shapes.PLAIN_SPACE)
            if pdf_shapes.colours(self._copy, space) != _IN_PLACE[name]:
                raise Broken
        drawn[b"/Font"] -= lost_notes.HELVETICA
        drawn[b"/ColorSpace"] -= _COLOURS

        def used(kind: bytes) -> Iterator[Value]:
            entries = self._copy.words((own if kind in own else page).get(kind))
            if drawn[kind] - entries.keys():
                raise Broken
            return (entries[name] for name in names & entries.keys())

        for one in used(b"/XObject"):
            words = self._copy.words(one)
            if words.get(b"/Subtype") == b"/Form":
                self._part(one, "form", lists, depth + 1)
            else:
                self._picture(one, lists.is_plain)
                if others and load_sheet.needs_its_bits(self._copy, words):
                    raise Broken
        colours = [*used(b"/ColorSpace")]
        for one in colours:
            self._check(one, pdf_shapes.SPACE)
        for one in used(b"/Pattern"):
            self._pattern(one, colours, lists, depth)
        for one in used(b"/ExtGState"):
            self._check(one, "state")
            self._see_state(one)
            mask = self._copy.get(self._copy.words(one).get(b"/SMask"))
            if isinstance(mask, dict):
                self._part(mask[b"/G"], "form", _Lists(lists.page, lists.page, False), depth + 1)
        for one in used(b"/Font"):
            self._font(one, lists, depth)
        for one in used(b"/Shading"):
            self._check(one, pdf_shapes.SHADING)

    def _see_state(self, value: Value) -> None:
        """Also a state for another part of the page: it can stand on the picture or around it."""
        words = self._copy.words(value)
        modes = {self._copy.get(one) for one in self._copy.items(words.get(b"/BM"))}
        changes = [self._copy.get(words[name]) for name in (b"/TR", b"/TR2") if name in words]
        if modes - _PLAIN_MODES or any(one not in _NO_CHANGE for one in changes):
            self.changes_colours = True

    def _pattern(self, value: Value, colours: list[Value], lists: _Lists, depth: int) -> None:
        if not self._copy.is_stream(value):
            self._check(value, "run")
            self._see_state(self._copy.words(value).get(b"/ExtGState"))
            return
        self._check(value, "tile")
        has_colour = self._copy.get(self._copy.words(value)[b"/PaintType"]) == b"1"
        self._part(value, "tile", _Lists(None, None, has_colour and lists.is_plain), depth + 1)
        if has_colour:
            return
        # These tiles have no colour. The content names one, of the space that stands behind "/Pattern".
        spaces = map(self._copy.items, colours)
        if not any(len(one) == 2 and one[0] == b"/Pattern" for one in spaces):
            raise Broken

    def _font(self, value: Value, lists: _Lists, depth: int) -> None:
        """PDFium draws wrong signs, or none, when a part of a font is missing."""
        if written(value) in self.fonts:
            return
        self._check(value, "drawn|composed|simple")
        font = self._copy.words(value)
        if b"/CharProcs" in font:
            self._check_widths(font)
            self._letters(font, font.get(b"/Resources", lists.own), depth)
            return
        inner = self._copy.items(font.get(b"/DescendantFonts"))
        whole = self._copy.words(inner[0]) if inner else font
        look = self._copy.words(whole.get(b"/FontDescriptor"))
        has_file = any(name in look for name in _FONT_FILES)
        letters = font.get(b"/ToUnicode")
        if self._copy.is_stream(letters):
            pdf_data.check_end_of_map(self._content(letters))
        elif letters is not None and not has_file:
            raise Broken  # PDFium does not read a name there, and nothing else says the letters.
        name = self._copy.get(font[b"/BaseFont"])
        if not isinstance(name, bytes):
            raise Broken
        # Some programs write the name as a text. Then nobody can say if it is a part.
        is_part = name[:1] != b"/" or _PART_OF_FONT.fullmatch(name)
        if is_part and not has_file:
            raise Broken
        if not inner:
            # Without "/Encoding" PDFium draws usual letters. A font can have signs of its own, and
            # many programs write only the name of a font that each reader has.
            is_own = has_file and self._copy.number(look[b"/Flags"]) & _OWN_LETTERS
            has_look = bool(look) or b"/Widths" in font or not _STANDARD.fullmatch(name)
            if has_look:
                self._check_widths(font)
            if has_look and b"/Encoding" not in font and not is_own:
                raise Broken
        self.fonts[written(value)] = has_file

    def _check_widths(self, font: dict[bytes, Value]) -> None:
        first, last = (self._copy.number(font.get(one)) for one in (b"/FirstChar", b"/LastChar"))
        if len(self._copy.items(font.get(b"/Widths"))) < last - first + 1:
            raise Broken

    def _letters(self, font: dict[bytes, Value], own: Value, depth: int) -> None:
        """A font whose letters are small drawings."""
        for letter in self._copy.words(font[b"/CharProcs"]).values():
            self._part(letter, "letter", _Lists(own, own, False), depth + 1)

    def _picture(self, value: Value, is_plain: bool) -> None:
        """A mask is a picture too. Scanners keep the letters there."""
        if not is_plain and isinstance(value, Ref):
            self.without_box.add(value)
        todo = [value]
        while todo:
            one = todo.pop()
            if not isinstance(one, Ref):
                raise Broken
            if one in self.pictures:
                continue
            self._check(one, "picture")
            self.pictures[one] = None
            words = self._copy.words(one)
            # A mask can also be a list of colours.
            masks = (words.get(b"/SMask"), words.get(b"/Mask"))
            for mask in masks:
                if self._copy.is_stream(mask):
                    todo.append(mask)
                    if isinstance(mask, Ref):
                        self._owners[mask].append(one)


def _number(value: Value) -> int:
    """The same number for the same list. The copy keeps each list as long as we look."""
    return value if isinstance(value, Ref) else id(value)
