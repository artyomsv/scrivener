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

from docproc import load_sheet, pdf_copy
from docproc.pdf_copy import Broken, PdfCopy, Ref, Value, names_in, written

MAX_PARTS = 20_000
# PDFium draws no form that is deeper than this, and says nothing.
MAX_DEPTH = 40
_FONT_FILES = (b"/FontFile", b"/FontFile2", b"/FontFile3")
_FONT_MAPS = (b"/Encoding", b"/CIDToGIDMap")
# PDFium draws nothing for these when they have no look. For the others it makes one.
_NEEDS_A_LOOK = frozenset([b"/Stamp", b"/Line", b"/Polygon", b"/PolyLine"])
# The bits of a note that nobody sees on a screen.
_HIDDEN = 2 | 32
# PDFium takes Helvetica for a font that no list has. Some programs that fill in forms rely on this.
_HELVETICA = frozenset([b"/Helv", b"/Helvetica"])
_NOTHING = (None, b"null", b"(", b"<>", b"/")
_OFF = b"/Off"
# PDFium writes this into a note when it made the look itself.
_MADE = b"/PDFIUM_HasGeneratedAP"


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
        """The page and its resources. It can have them from the list above it."""
        found: list[tuple[dict[bytes, Value], Value]] = []
        todo: list[tuple[Value, Value]] = [
            (self._copy.words(self._copy.end.get(b"/Root")).get(b"/Pages"), None)
        ]
        for _ in range(MAX_PARTS + pages):
            if not todo:
                break
            one, resources = todo.pop()
            words = self._copy.words(one)
            resources = words.get(b"/Resources", resources)
            if b"/Kids" in words:
                kids = self._copy.items(words[b"/Kids"])
                todo += [(kid, resources) for kid in reversed(kids)]
            elif words:
                found.append((words, resources))
        # Else PDFium counts in another way, and this would be another page.
        if todo or len(found) != pages:
            raise Broken
        return found[page]

    def _page(self, words: dict[bytes, Value], resources: Value) -> None:
        lists = _Lists(resources, resources)
        parts = self._copy.items(self._there(words.get(b"/Contents")))
        content = b"\n".join([self._content(one) for one in parts])
        self._todo.append((content, lists, 0))
        for note in self._copy.items(self._there(words.get(b"/Annots"))):
            self._note(self._copy.words(self._there(note)), lists)

    def _note(self, note: dict[bytes, Value], lists: _Lists) -> None:
        if self._copy.number(note.get(b"/F", b"0")) & _HIDDEN:
            return
        look = self._there(self._copy.words(self._there(note.get(b"/AP"))).get(b"/N"))
        kind = self._copy.get(note.get(b"/Subtype"))
        # PDFium makes the look of a typed text only in some files, and leaves out letters.
        is_made = _MADE in note or not self._copy.is_stream(look)
        texts = (note.get(b"/Contents"), note.get(b"/RC"))
        if kind == b"/FreeText" and is_made and any(map(self._is_value, texts)):
            raise Broken
        if not self._copy.is_stream(look):
            # A look for each state. Only one of them shows.
            looks = self._copy.words(look)
            state = self._state(note)
            look = self._there(looks.get(state))
            if not self._copy.is_stream(look):
                if state != _OFF or (not looks and self._needs_a_look(kind, note)):
                    raise Broken
                return
        self._part(look, lists, 0)

    def _state(self, note: dict[bytes, Value]) -> bytes:
        """The state of a box, as PDFium finds it. A box that is not ticked can have no look."""
        above = self._copy.words(note.get(b"/Parent"))
        for one in (note.get(b"/AS"), note.get(b"/V"), above.get(b"/V")):
            state = self._copy.get(one)
            if isinstance(state, bytes) and state not in _NOTHING:
                return b"/" + state[1:]
        return _OFF

    def _needs_a_look(self, kind: Value, note: dict[bytes, Value]) -> bool:
        """Something to see. A field of the form got its look from PDFium before."""
        if kind != b"/Widget":
            return kind in _NEEDS_A_LOOK
        for _ in range(MAX_DEPTH):
            if self._is_value(note.get(b"/V")):
                return True
            note = self._copy.words(note.get(b"/Parent"))
            if not note:
                return False
        raise Broken

    def _is_value(self, value: Value) -> bool:
        """A text, a name, a list or a stream. A signature is none of them."""
        found = self._copy.get(self._there(value))
        if isinstance(found, dict):
            return self._copy.is_stream(value)
        return found not in (*_NOTHING, _OFF, [])

    def _there(self, value: Value) -> Value:
        """Broken: the file names an object that it does not have."""
        if isinstance(value, Ref) and self._copy.get(value) is None:
            raise Broken
        return value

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
        lists = _Lists(self._own(self._copy.words(value), lists.own), lists.page)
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
            whose = page if self._copy.get(own.get(kind)) in (None, b"null") else own
            entries = self._copy.words(whose.get(kind))
            missing = drawn[kind] - entries.keys()
            if missing and not (kind == b"/Font" and missing <= _HELVETICA):
                raise Broken
            return (self._there(entries[name]) for name in names & entries.keys())

        for one in used(b"/XObject"):
            self._object(one, lists, depth + 1)
        for one in used(b"/Pattern"):
            if self._copy.get(self._copy.words(one).get(b"/PatternType")) == b"1":
                self._part(one, _Lists(None, None), depth + 1)
        for one in used(b"/ExtGState"):
            state = self._copy.words(one)
            mask = self._copy.get(self._there(state.get(b"/SMask")))
            if isinstance(mask, dict):
                self._part(mask.get(b"/G"), _Lists(lists.page, lists.page), depth + 1)
            # PDFium takes Helvetica in place of this font, and the signs are wrong or missing.
            if self._copy.items(state.get(b"/Font")):
                raise Broken
        for one in used(b"/Font"):
            self._font(one, lists, depth)

    def _font(self, value: Value, lists: _Lists, depth: int) -> None:
        """PDFium draws wrong signs, or none, when a part of a font is missing."""
        font = self._copy.words(self._there(value))
        if self._copy.get(font.get(b"/Subtype")) == b"/Type3":
            own = self._own(font, lists.own)
            for letter in self._copy.words(self._there(font.get(b"/CharProcs"))).values():
                self._part(letter, _Lists(own, own), depth + 1)
            return
        if written(value) in self.fonts:
            return
        inner = self._copy.items(self._there(font.get(b"/DescendantFonts")))
        parts = [font, *(self._copy.words(self._there(one)) for one in inner)]
        parts += [self._copy.words(self._there(one.get(b"/FontDescriptor"))) for one in parts]
        for part in parts:
            for name, one in part.items():
                if name != b"/ToUnicode":  # It is only for the text.
                    self._there(one)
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
            # A mask can also be a list of colours.
            masks = (words.get(b"/SMask"), words.get(b"/Mask"))
            todo += [mask for mask in masks if isinstance(mask, Ref) and not self._is_list(mask)]

    def _is_list(self, value: Value) -> bool:
        return isinstance(self._copy.get(value), list)


def _number(value: Value) -> int:
    """The same number for the same list. The copy keeps each list as long as we look."""
    return value if isinstance(value, Ref) else id(value)
