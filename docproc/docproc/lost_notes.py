"""Finds the look of a note or a field, as PDFium does (part 05, section 6.3).

PDFium makes the look of some of them itself. What it then leaves out or cuts is lost.
"""

from collections.abc import Iterator

from docproc import pdf_shapes
from docproc.pdf_copy import Broken, PdfCopy, Ref, Value, names_in, signs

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
# The bit of a list that shows only its value.
_CLOSED_LIST = 1 << 17
# PDFium looks no further up for the words of a field.
_MAX_ABOVE = 32
_NOTHING: tuple[Value, ...] = (None, b"null", b"(", b"<>", b"/", b"/Off", [])
_OFF = b"/Off"
# PDFium takes Helvetica for a font that no list has. Some programs that fill in forms rely on this.
HELVETICA = frozenset([b"/Helv", b"/Helvetica"])
_TYPED = (b"/Contents", b"/RC")
# PDFium writes this into a note when it made the look itself.
_MADE = b"/PDFIUM_HasGeneratedAP"


def look_of(copy: PdfCopy, note: dict[bytes, Value]) -> tuple[Value, Value]:
    """The look that shows, and the font with which PDFium writes the value of a field.

    None: there is nothing to see, or no value. Broken: something would be missing.

    pdf_shapes has seen the note before.
    """
    flags, kind = copy.number(note.get(b"/F", b"0")), note[b"/Subtype"]
    if flags & _HIDDEN:
        return None, None
    look = copy.words(note.get(b"/AP")).get(b"/N")
    font = _font_of_value(copy, note, look) if kind == b"/Widget" else None
    # PDFium does not know where to draw it.
    if b"/Rect" not in note and kind not in _CAN_BE_EMPTY - {b"/Widget", b"/FreeText"}:
        raise Broken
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
            return None, font
        look = looks[state]
    # PDFium leaves out a field of the form with this bit. The bit is for notes of an unknown kind.
    if kind == b"/Widget" and flags & _INVISIBLE:
        raise Broken
    return look, font


def check_before(before: PdfCopy, page: Ref) -> None:
    """Broken: a field of this page names a look that the file does not have.

    "before" is from the time before PDFium reads the form. Then it puts a new look in this place.
    """
    for note in before.items(before.words(page).get(b"/Annots")):
        words = before.words(note)
        if before.get(words.get(b"/Subtype")) != b"/Widget" or b"/AP" not in words:
            continue
        if before.words(words[b"/AP"]).get(b"/N") is None:
            raise Broken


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


def _font_of_value(copy: PdfCopy, field: dict[bytes, Value], look: Value) -> Value:
    """In its own look PDFium cuts a long text, and shows no number and no name.

    The copy does not say who made the look. So this counts for each field.
    """
    for words in _with_lists_above(copy, field):
        pdf_shapes.check(copy, words, "field" if words is not field else "note")
    kind = _of_field(copy, field, b"/FT")
    if kind is None:
        raise Broken
    value = _of_field(copy, field, b"/V")
    # A list shows all that a person can choose, also without a value.
    is_list = kind == b"/Ch" and _of_field(copy, field, b"/Opt") is not None
    has_text = is_list or _is_value(copy, value)
    # PDFium finds a field by its name, and makes a look only for one of a form.
    form = copy.words(copy.words(copy.end[b"/Root"]).get(b"/AcroForm"))
    needs_look = has_text or b"/MK" in field
    has_name = _is_value(copy, _of_field(copy, field, b"/T"))
    if needs_look and (not has_name or (not form and look is None)):
        raise Broken
    if not has_text or kind not in (b"/Tx", b"/Ch"):
        return None
    for one in copy.items(value) if kind == b"/Ch" else [value]:
        found = copy.get(one)
        if found is None or copy.is_stream(one):
            continue
        if not isinstance(found, bytes) or found[:1] not in (b"(", b"<"):
            raise Broken
    if kind == b"/Ch":
        _check_choice(copy, field, value)
    most = copy.decimal(_of_field(copy, field, b"/MaxLen")) if kind == b"/Tx" else 0
    if 0 < most < len(_letters(copy, value)):
        raise Broken
    # Somebody has split a file, and the form is gone. Then the field has its own look.
    return _font_of_field(copy, field, form) if form else None


def _font_of_field(copy: PdfCopy, field: dict[bytes, Value], form: dict[bytes, Value]) -> Value:
    """PDFium writes the value with the font that "/DA" names, or with another one and says nothing."""
    words = _of_field(copy, field, b"/DA")
    names = names_in(signs(copy.get(form.get(b"/DA") if words is None else words)))[1][b"/Font"]
    fonts = copy.words(copy.words(form.get(b"/DR")).get(b"/Font"))
    if len(names) != 1 or names - fonts.keys() - HELVETICA:
        raise Broken
    return fonts.get(names.pop())


def _check_choice(copy: PdfCopy, field: dict[bytes, Value], value: Value) -> None:
    """An open list shows a value only when it has it."""
    if int(copy.decimal(_of_field(copy, field, b"/Ff"))) & _CLOSED_LIST or not _is_value(
        copy, value
    ):
        return
    every = [copy.items(one) for one in copy.items(_of_field(copy, field, b"/Opt"))]
    there = {_letters(copy, text) for one in every for text in one}
    if not {_letters(copy, one) for one in copy.items(value)} <= there:
        raise Broken


def _letters(copy: PdfCopy, text: Value) -> str:
    """The letters of a text, in the form in which PDFium writes it."""
    value = copy.get(text)
    if isinstance(value, dict):
        raise Broken  # A text in a stream is not read, so nobody can say if it is cut.
    if not isinstance(value, bytes):
        return ""
    data = signs(value)
    for sign, code in (
        (b"\xfe\xff", "utf-16-be"),
        (b"\xff\xfe", "utf-16-le"),
        (b"\xef\xbb\xbf", "utf-8"),
    ):
        if data.startswith(sign):
            return data[len(sign) :].decode(code, "replace")
    return data.decode("latin-1")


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
