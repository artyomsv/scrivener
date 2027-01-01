"""Finds the look of a note or a field, as PDFium does (part 05, section 6.3).

PDFium makes the look of some of them itself. What it then leaves out or cuts is lost.
"""

import re
from collections.abc import Iterator

from docproc import pdf_shapes
from docproc.pdf_copy import Broken, PdfCopy, Value

# PDFium makes a look for these, but only when the note says nothing about one. Some need their lines.
_GETS_A_LOOK: dict[Value, bytes] = {
    b"/Circle": b"/Rect",
    b"/Square": b"/Rect",
    b"/Text": b"/Rect",
    b"/Ink": b"/InkList",
    b"/Highlight": b"/QuadPoints",
    b"/Squiggly": b"/QuadPoints",
    b"/StrikeOut": b"/QuadPoints",
    b"/Underline": b"/QuadPoints",
}
# Nothing of the paper: a place to click, and the small sign of a file, a sound or a film.
_CAN_BE_EMPTY = frozenset(
    b"/Link /Popup /FileAttachment /Sound /Movie /Screen /RichMedia /3D /Widget /FreeText".split()
)
# The bits of a note that nobody sees on a screen.
_HIDDEN = 2 | 32
_INVISIBLE = 1
# PDFium looks no further up for the words of a field.
_MAX_ABOVE = 32
_NOTHING: tuple[Value, ...] = (None, b"null", b"(", b"<>", b"/", b"/Off", [])
_OFF = b"/Off"
_TYPED = (b"/Contents", b"/RC")
# PDFium writes this into a note when it made the look itself.
_MADE = b"/PDFIUM_HasGeneratedAP"
_ESCAPED = re.compile(rb"\\.", re.DOTALL)


def look_of(copy: PdfCopy, note: dict[bytes, Value]) -> Value:
    """The look that shows, or None when there is nothing to see. Broken: something would be missing.

    pdf_shapes has seen the note before.
    """
    flags, kind = copy.number(note.get(b"/F", b"0")), note[b"/Subtype"]
    if flags & _HIDDEN:
        return None
    look = copy.words(note.get(b"/AP")).get(b"/N")
    # PDFium does not know where to draw it.
    if b"/Rect" not in note and kind not in _CAN_BE_EMPTY - {b"/Widget", b"/FreeText"}:
        raise Broken
    if kind == b"/Widget":
        _check_value(copy, note)
    if (_MADE in note or not copy.is_stream(look)) and (
        # PDFium makes the look of a typed text only in some files, and leaves out letters.
        (kind == b"/FreeText" and any(_is_value(copy, note.get(one)) for one in _TYPED))
        or _GETS_A_LOOK.get(kind, b"/Subtype") not in note
    ):
        raise Broken
    if not copy.is_stream(look):
        # A look for each state. Only one of them shows.
        looks, state = copy.words(look), _state(copy, note)
        if state not in looks:
            # PDFium makes no look for a note that has an empty one.
            is_made = kind in _GETS_A_LOOK and look is None
            if state != _OFF or not (is_made or kind in _CAN_BE_EMPTY):
                raise Broken
            return None
        look = looks[state]
    # PDFium leaves out a field of the form with this bit. The bit is for notes of an unknown kind.
    if kind == b"/Widget" and flags & _INVISIBLE:
        raise Broken
    return look


def _state(copy: PdfCopy, note: dict[bytes, Value]) -> Value:
    """The state of a box. A box that is not ticked can have no look."""
    # Without "/AS" PDFium never draws a tick of the form, and others only when the value is near.
    if (
        b"/AS" not in note
        and note[b"/Subtype"] == b"/Widget"
        and _is_value(copy, _of_field(copy, note, b"/V"))
    ):
        raise Broken
    return note.get(b"/AS", _OFF)


def _check_value(copy: PdfCopy, field: dict[bytes, Value]) -> None:
    """In its own look PDFium cuts a long text, and shows no number and no name.

    The copy does not say who made the look. So this counts for each field.
    """
    for words in _with_lists_above(copy, field):
        pdf_shapes.check(copy, words, "field" if words is not field else "note")
    kind = _of_field(copy, field, b"/FT")
    if kind is None:
        raise Broken
    value = _of_field(copy, field, b"/V")
    if not _is_value(copy, value):
        return
    # PDFium finds a field by its name.
    if _of_field(copy, field, b"/T") is None:
        raise Broken
    if kind not in (b"/Tx", b"/Ch"):
        return
    # With this it writes the value.
    form = copy.words(copy.words(copy.end[b"/Root"]).get(b"/AcroForm"))
    if _of_field(copy, field, b"/DA") is None and b"/DA" not in form:
        raise Broken
    for one in copy.items(value) if kind == b"/Ch" else [value]:
        found = copy.get(one)
        if found is None or copy.is_stream(one):
            continue
        if not isinstance(found, bytes) or found[:1] not in (b"(", b"<"):
            raise Broken
    most = copy.get(_of_field(copy, field, b"/MaxLen")) if kind == b"/Tx" else None
    if most is not None and 0 < _whole_number(most) < _length(copy, value):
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
        if name in words:
            return words[name]
    return None


def _with_lists_above(copy: PdfCopy, field: dict[bytes, Value]) -> Iterator[dict[bytes, Value]]:
    for _ in range(_MAX_ABOVE):
        if not field:
            return
        yield field
        field = copy.words(field.get(b"/Parent"))
    raise Broken


def _is_value(copy: PdfCopy, value: Value) -> bool:
    """A text, a name, a list or a stream. A signature is none of them."""
    found = copy.get(value)
    return copy.is_stream(value) if isinstance(found, dict) else found not in _NOTHING
