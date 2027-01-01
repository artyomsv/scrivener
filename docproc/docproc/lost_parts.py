"""Finds what a page of a PDF should show, but PDFium leaves out without a word (part 05, 6.3).

A scan would then look like a white page, and nobody could see that the paper is not shown. PDFium
writes a copy of the file, and this follows the names that the page really uses: its content, forms,
notes, patterns, masks, fonts and drawn letters. load_sheet then looks at each picture and font.
"""

import io
from collections.abc import Iterator
from typing import NamedTuple

from pypdfium2 import PdfDocument
from pypdfium2 import raw as pdfium

from docproc import load_sheet, lost_notes, pdf_copy
from docproc.pdf_copy import Broken, PdfCopy, Ref, Value, names_in, written

MAX_PARTS = 20_000
# PDFium draws no form that is deeper than this, and says nothing.
MAX_DEPTH = 40
_FROM_ABOVE = frozenset([b"/Resources", b"/MediaBox", b"/CropBox", b"/Rotate"])
_FONT_FILES = (b"/FontFile", b"/FontFile2", b"/FontFile3")
_OF_FORM = (b"/BBox", b"/Matrix")
_OF_PATTERN = (b"/PaintType", b"/BBox", b"/XStep", b"/YStep")
_OF_PICTURE = (b"/ImageMask", b"/ColorSpace", b"/Decode")
_FONT_MAPS = (b"/Encoding", b"/CIDToGIDMap")
_EMPTY = (None, b"null")
# PDFium takes Helvetica for a font that no list has. Some programs that fill in forms rely on this.
_HELVETICA = frozenset([b"/Helv", b"/Helvetica"])


def check(document: PdfDocument, page: int) -> None:
    """Broken: a part of this page would be missing in its picture. Pages count from 0."""
    file = io.BytesIO()
    document.save(file, flags=pdfium.FPDF_REMOVE_SECURITY)
    copy = PdfCopy(file.getvalue())
    file.close()
    parts = _Parts(copy, page, len(document))
    load_sheet.check(copy, list(parts.pictures), parts.fonts)
    # A picture that is written into the content has no object, so it is not on the test page.
    if parts.has_inner_pictures and load_sheet.has_lost_picture(document[page]):
        raise Broken


class _Lists(NamedTuple):
    """The names that a part can use: those of its own, and for a kind without a list those of the page."""

    own: Value
    page: Value


class _Level(NamedTuple):
    """A page or a list of pages, and the list that leads to it."""

    words: dict[bytes, Value]
    above: "_Level | None"


def _levels(level: _Level | None) -> Iterator[dict[bytes, Value]]:
    while level:
        yield level.words
        level = level.above


class _Parts:
    """Follows the page without recursion. "pictures" holds each picture once, also the masks.

    "fonts" has each font as a PDF writes it, and says if it names a file with its letters.
    """

    def __init__(self, copy: PdfCopy, page: int, pages: int) -> None:
        self.pictures: dict[Ref, None] = {}
        self.fonts: dict[bytes, bool] = {}
        self.has_inner_pictures = False
        self._copy = copy
        self._room = pdf_copy.MAX_CONTENT
        self._seen: dict[tuple[int, int, int], int] = {}
        self._todo: list[tuple[bytes, _Lists, int]] = []
        self._page(*self._leaf(page, pages))
        for _ in range(MAX_PARTS):
            if not self._todo:
                return
            self._follow(*self._todo.pop())
        raise Broken

    def _leaf(self, page: int, pages: int) -> tuple[dict[bytes, Value], Value]:
        """The page and its resources. It can have them from a list above it."""
        found: list[_Level] = []
        todo: list[tuple[Value, _Level | None]] = [
            (self._copy.words(self._copy.end.get(b"/Root")).get(b"/Pages"), None)
        ]
        for _ in range(MAX_PARTS + pages):
            if not todo:
                break
            one, above = todo.pop()
            level = _Level(self._copy.words(one), above)
            # PDFium counts an entry that is not there as a page too.
            if not level.words:
                raise Broken
            if b"/Kids" in level.words:
                kids = self._copy.items(level.words[b"/Kids"])
                todo += [(kid, level) for kid in reversed(kids)]
            else:
                found.append(level)
        # Else PDFium counts in another way, and this would be another page.
        if todo or len(found) != pages:
            raise Broken
        # PDFium does not come down to the page like this. It goes up, from "/Parent" to "/Parent".
        words = self._from_above(_levels(found[page]))
        # Without a size it takes US Letter, and cuts the top of an A4 page.
        upward = self._from_above(self._parents(found[page].words))
        if words != upward or b"/MediaBox" not in words:
            raise Broken
        return found[page].words, words.get(b"/Resources")

    def _from_above(self, levels: Iterator[dict[bytes, Value]]) -> dict[bytes, Value]:
        """What a page can have from a list above it. The nearest one counts."""
        found: dict[bytes, Value] = {}
        for words in levels:
            for name in _FROM_ABOVE - found.keys():
                if self._copy.get(self._copy.there(words.get(name))) not in _EMPTY:
                    found[name] = words[name]
        return found

    def _parents(self, words: dict[bytes, Value]) -> Iterator[dict[bytes, Value]]:
        for _ in range(MAX_PARTS):
            if not words:
                return
            yield words
            words = self._copy.words(words.get(b"/Parent"))
        raise Broken

    def _page(self, words: dict[bytes, Value], resources: Value) -> None:
        lists = _Lists(resources, resources)
        parts = self._copy.items(self._copy.there(words.get(b"/Contents")))
        content = b"\n".join([self._content(one) for one in parts])
        self._todo.append((content, lists, 0))
        for note in self._copy.items(self._copy.there(words.get(b"/Annots"))):
            look = lost_notes.look_of(self._copy, self._copy.words(self._copy.there(note)))
            if look is not None:
                self._part(look, lists, 0)

    def _content(self, value: Value) -> bytes:
        content = self._copy.unpacked(value, self._room)
        self._room -= len(content)
        return content

    def _part(self, value: Value, lists: _Lists, depth: int) -> None:
        """A form, a pattern or a letter: it has content and can have resources of its own.

        Without them its names are in the list of the part that draws it. So it can be good in one
        place and lost in another one, and also when it is deeper.
        """
        if not isinstance(value, Ref) or depth > MAX_DEPTH:
            raise Broken
        words = self._copy.words(value)
        for name in _OF_FORM:
            self._copy.check_whole(words.get(name))
        lists = _Lists(self._own(words, lists.own), lists.page)
        place = (value, _number(lists.own), _number(lists.page))
        if self._seen.get(place, -1) >= depth:
            return
        self._seen[place] = depth
        self._todo.append((self._content(value), lists, depth))

    def _own(self, words: dict[bytes, Value], above: Value) -> Value:
        own = words.get(b"/Resources")
        return own if isinstance(self._copy.get(own), dict) else above

    def _follow(self, content: bytes, lists: _Lists, depth: int) -> None:
        names, drawn = names_in(content)
        self.has_inner_pictures |= all(word in content for word in (b"BI", b"ID", b"EI"))
        own, page = self._copy.words(lists.own), self._copy.words(lists.page)

        def used(kind: bytes) -> Iterator[Value]:
            whose = page if self._copy.get(self._copy.there(own.get(kind))) in _EMPTY else own
            entries = self._copy.words(whose.get(kind))
            missing = drawn[kind] - entries.keys()
            if missing and not (kind == b"/Font" and missing <= _HELVETICA):
                raise Broken
            return (self._copy.there(entries[name]) for name in names & entries.keys())

        for one in used(b"/XObject"):
            self._object(one, lists, depth + 1)
        for one in used(b"/Pattern"):
            self._pattern(one, depth + 1)
        for one in used(b"/ExtGState"):
            state = self._copy.words(one)
            mask = self._copy.get(self._copy.there(state.get(b"/SMask")))
            if isinstance(mask, dict):
                self._part(mask.get(b"/G"), _Lists(lists.page, lists.page), depth + 1)
            # PDFium takes Helvetica in place of this font, and the signs are wrong or missing.
            if self._copy.items(state.get(b"/Font")):
                raise Broken
        for one in used(b"/Font"):
            self._font(one, lists, depth)
        for one in (*used(b"/ColorSpace"), *used(b"/Shading")):
            self._copy.check_whole(one)

    def _pattern(self, value: Value, depth: int) -> None:
        """A small drawing that repeats, or colours that run into each other."""
        words = self._copy.words(value)
        kind = self._copy.get(words.get(b"/PatternType"))
        if kind == b"2":
            self._copy.check_whole(value)
            return
        # Without one of these, or with a step of 0, PDFium draws nothing, at least in some sizes.
        needs = [self._copy.get(words.get(name)) for name in _OF_PATTERN]
        if kind != b"1" or any(one in _EMPTY or _is_zero(one) for one in needs):
            raise Broken
        self._part(value, _Lists(None, None), depth)

    def _font(self, value: Value, lists: _Lists, depth: int) -> None:
        """PDFium draws wrong signs, or none, when a part of a font is missing."""
        font = self._copy.words(self._copy.there(value))
        self._copy.check_whole(font)
        if self._copy.get(font.get(b"/Subtype")) == b"/Type3":
            own = self._own(font, lists.own)
            letters = self._copy.words(font.get(b"/CharProcs"))
            # Without one of the two, no sign has a letter.
            if not letters or self._copy.get(font.get(b"/Encoding")) in _EMPTY:
                raise Broken
            for letter in letters.values():
                self._part(letter, _Lists(own, own), depth + 1)
            return
        if written(value) in self.fonts:
            return
        inner = self._copy.items(font.get(b"/DescendantFonts"))
        parts = [font, *map(self._copy.words, inner)]
        parts += [self._copy.words(one.get(b"/FontDescriptor")) for one in parts]
        files = [part[name] for part in parts for name in _FONT_FILES if name in part]
        maps = [part[name] for part in parts for name in _FONT_MAPS if name in part]
        for one in files + [one for one in maps if self._copy.is_stream(one)]:
            self._content(one)
        self.fonts[written(value)] = bool(files)

    def _object(self, value: Value, lists: _Lists, depth: int) -> None:
        kind = self._copy.get(self._copy.words(value).get(b"/Subtype"))
        if kind == b"/Form":
            self._part(value, lists, depth)
        elif kind == b"/Image":
            self._picture(value)
        else:
            raise Broken

    def _picture(self, value: Value) -> None:
        """A mask is a picture too. Scanners keep the letters there."""
        todo = [value]
        while todo:
            one = todo.pop()
            if not isinstance(one, Ref) or not self._copy.is_stream(one):
                raise Broken
            if one in self.pictures:
                continue
            self.pictures[one] = None
            words = self._copy.words(one)
            for name in _OF_PICTURE:
                self._copy.check_whole(words.get(name))
            # A mask can also be a list of colours.
            masks = (words.get(b"/SMask"), words.get(b"/Mask"))
            todo += [mask for mask in masks if isinstance(mask, Ref) and not self._is_list(mask)]

    def _is_list(self, value: Value) -> bool:
        return isinstance(self._copy.get(value), list)


def _is_zero(value: Value) -> bool:
    return isinstance(value, bytes) and not value.strip(b"+-.0")


def _number(value: Value) -> int:
    """The same number for the same list. The copy keeps each list as long as we look."""
    return value if isinstance(value, Ref) else id(value)
