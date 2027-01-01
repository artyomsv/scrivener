"""Finds the look of a note or a field, as PDFium does (part 05, section 6.3).

PDFium makes the look of some of them itself. What it then leaves out or cuts is lost.
"""

import re
from collections.abc import Iterator

from docproc.pdf_copy import Broken, PdfCopy, Value

# PDFium makes a look for these, but only when the note says nothing about one.
_GETS_A_LOOK = frozenset(
    b"/Circle /Highlight /Ink /Square /Squiggly /StrikeOut /Text /Underline".split()
)
# Nothing of the paper: a place to click, and the small sign of a file, a sound or a film.
_SHOWS_NOTHING = frozenset(
    b"/Link /Popup /FileAttachment /Sound /Movie /Screen /RichMedia /3D".split()
)
_CAN_BE_EMPTY = _SHOWS_NOTHING | {b"/Widget", b"/FreeText"}
_DRAWS = (b"/Rect", b"/InkList", b"/QuadPoints", b"/BS", b"/C")
# The bits of a note that nobody sees on a screen.
_HIDDEN = 2 | 32
_INVISIBLE = 1
# PDFium looks no further up for the words of a field.
_MAX_ABOVE = 32
_EMPTY = (None, b"null")
_NOTHING = (*_EMPTY, b"(", b"<>", b"/")
_OFF = b"/Off"
# PDFium writes this into a note when it made the look itself.
_MADE = b"/PDFIUM_HasGeneratedAP"
_ESCAPED = re.compile(rb"\\.", re.DOTALL)


def look_of(copy: PdfCopy, note: dict[bytes, Value]) -> Value:
    """The look that shows, or None when there is nothing to see. Broken: something would be missing."""
    if not note:
        return None  # Somebody has deleted it.
    flags = copy.number(note.get(b"/F", b"0"))
    if flags & _HIDDEN:
        return None
    for name in _DRAWS:
        copy.check_whole(note.get(name))
    kind = copy.get(note.get(b"/Subtype"))
    if kind not in _SHOWS_NOTHING and not copy.items(note.get(b"/Rect")):
        raise Broken  # PDFium does not know where to draw it.
    look = copy.there(copy.words(copy.there(note.get(b"/AP"))).get(b"/N"))
    if kind == b"/Widget":
        _check_value(copy, note)
    elif kind == b"/FreeText":
        _check_typed(copy, note, look)
    if not copy.is_stream(look):
        # A look for each state. Only one of them shows.
        looks, state = copy.words(look), _state(copy, note)
        shown = copy.there(looks.get(state))
        if not copy.is_stream(shown):
            # PDFium makes no look for a note that has an empty one.
            is_made = kind in _GETS_A_LOOK and copy.get(look) in _EMPTY
            if state != _OFF or not (is_made or kind in _CAN_BE_EMPTY):
                raise Broken
            return None
        look = shown
    # PDFium leaves out a field of the form with this bit. The bit is for notes of an unknown kind.
    if kind == b"/Widget" and flags & _INVISIBLE:
        raise Broken
    return look


def _check_typed(copy: PdfCopy, note: dict[bytes, Value], look: Value) -> None:
    """PDFium makes the look of a typed text only in some files, and leaves out letters."""
    is_made = _MADE in note or not copy.is_stream(look)
    if is_made and any(_is_value(copy, note.get(name)) for name in (b"/Contents", b"/RC")):
        raise Broken


def _state(copy: PdfCopy, note: dict[bytes, Value]) -> bytes:
    """The state of a box. A box that is not ticked can have no look."""
    state = copy.get(copy.there(note.get(b"/AS")))
    if isinstance(state, bytes) and state not in _NOTHING:
        return b"/" + state[1:]
    if copy.get(note.get(b"/Subtype")) != b"/Widget":
        return _OFF
    # Without "/AS" PDFium never draws a tick of the form, and others only when the value is near.
    if _is_value(copy, _of_field(copy, note, b"/V")):
        raise Broken
    return _OFF


def _check_value(copy: PdfCopy, field: dict[bytes, Value]) -> None:
    """In its own look PDFium cuts a long text, and shows no number and no name.

    The copy does not say who made the look. So this counts for each field.
    """
    kind = copy.get(_of_field(copy, field, b"/FT"))
    if kind not in (b"/Tx", b"/Ch"):
        return
    value = _of_field(copy, field, b"/V")
    for one in copy.items(value) if kind == b"/Ch" else [value]:
        found = copy.get(one)
        if found in _EMPTY or copy.is_stream(one):
            continue
        if not isinstance(found, bytes) or found[:1] not in (b"(", b"<"):
            raise Broken
    most = copy.get(_of_field(copy, field, b"/MaxLen")) if kind == b"/Tx" else None
    if most not in _EMPTY and 0 < _whole_number(most) < _length(copy, value):
        raise Broken


def _whole_number(value: Value) -> int:
    try:
        return int(float(value)) if isinstance(value, bytes) else 0
    except (ValueError, OverflowError) as error:
        raise Broken from error


def _length(copy: PdfCopy, text: Value) -> int:
    """The letters of a text, in the form in which PDFium writes it."""
    value = copy.get(text)
    if isinstance(value, dict):
        raise Broken  # A text in a stream is not read, so nobody can say if it is cut.
    if not isinstance(value, bytes):
        return 0
    if value[:1] == b"<":
        digits = value[1:-1]
        data = bytes.fromhex((digits + b"0" * (len(digits) % 2)).decode("ascii"))
    else:
        data = _ESCAPED.sub(lambda found: found[0][1:], value[1:])
    for sign, code in (
        (b"\xfe\xff", "utf-16-be"),
        (b"\xff\xfe", "utf-16-le"),
        (b"\xef\xbb\xbf", "utf-8"),
    ):
        if data.startswith(sign):
            return len(data[len(sign) :].decode(code, "replace"))
    return len(data)


def _of_field(copy: PdfCopy, field: dict[bytes, Value], name: bytes) -> Value:
    """A field can have its words from a list above it."""
    for words in _with_lists_above(copy, field):
        if copy.get(copy.there(words.get(name))) not in _EMPTY:
            return words[name]
    return None


def _with_lists_above(copy: PdfCopy, field: dict[bytes, Value]) -> Iterator[dict[bytes, Value]]:
    for _ in range(_MAX_ABOVE):
        if not field:
            return
        yield field
        field = copy.words(copy.there(field.get(b"/Parent")))
    raise Broken


def _is_value(copy: PdfCopy, value: Value) -> bool:
    """A text, a name, a list or a stream. A signature is none of them."""
    found = copy.get(copy.there(value))
    if isinstance(found, dict):
        return copy.is_stream(value)
    return found not in (*_NOTHING, _OFF, [])
