"""T-DOC-18: whatever is changed in a good file, the picture is the same or the check says "not sure".

No person chose these changes. Each object that the page reaches is taken, and each entry of it is
taken away, emptied, led nowhere, led to a copy, given another kind, put into a list or taken out of
one, or is the last one that is left. A list also gets empty. And the content of each object is cut or
taken away.
"""

import io
import time
import zlib
from collections.abc import Callable, Iterator
from pathlib import Path
from typing import Any, NamedTuple

import pytest
from pypdfium2 import PdfDocument

from docproc import grey_box, image_worker, lost_parts
from docproc.pdf_copy import Broken, PdfCopy, Ref, Value
from docproc.pdf_copy import written as value_of
from tests.good_words import ALL
from tests.pdfs import file
from tests.samples import MEASURED

LIMIT = 180  # seconds for all files together
SIDE = 300
NOWHERE, COPY = Ref(9_998), Ref(9_999)
# In a longer list only the first, the middle and the last entry are changed.
SHORT = 9

# What the PDF rules allow to be left out. Without it the file is another good file, and nobody can
# see that something is gone (part 05, 6.3, names this). "/Name[]" is a part of a list: a list that
# needs its whole length is not here, also when all of it can be gone.
CAN_BE_GONE = {
    b"/Rotate": "the page is not turned",
    b"/CropBox": "all of the page shows",
    b"/Matrix": "a form has its own size, and a measured colour its usual mix",
    b"/Annots": "somebody deleted the notes",
    b"/Annots[]": "somebody deleted the note",
    b"/Contents[]": "a page can have less content",
    b"/Decode": "the colours are not turned",
    b"/BlackIs1": "the colours are not turned",
    b"/SMask": "nothing is see-through",
    b"/Mask": "nothing is see-through",
    b"/SMaskInData": "nothing is see-through",
    b"/ca": "nothing is see-through",
    b"/CA": "no line is see-through, or the button has no text",
    b"/BM": "the colours are not mixed",
    b"/BM[]": "another way to mix counts",
    b"/TR": "the colours are not changed",
    b"/TR2": "the colours are not changed",
    b"/Gamma": "the colours have their usual tone",
    b"/Matte": "no colour is mixed into the picture",
    b"/Background": "there is no colour around the gradient",
    b"/Extend": "there is no colour around the gradient",
    b"/BBox": "a gradient has no frame. A form needs its frame, and then it is found",
    b"/D": "the line has no gaps",
    b"/D[]": "the line has other gaps",
    b"/S": "the line has no gaps",
    b"/Border": "the line has the usual width",
    b"/Border[]": "the line has no gaps",
    b"/LW": "the line has the usual width",
    b"/LC": "the line has the usual ends",
    b"/LJ": "the line has the usual corners",
    b"/C": "the note is black, or has no colour",
    b"/C[]": "one number is a grey",
    b"/IC": "the note is not filled",
    b"/IC[]": "one number is a grey",
    b"/BS": "the line has the usual width",
    b"/W": "the line, or the letter, has the usual width",
    b"/W[]": "the letter has the usual width",
    b"/W2": "the letter has the usual height",
    b"/W2[]": "the letter has the usual height",
    b"/DW2": "the letters have the usual height",
    b"/InkList[]": "a pen can have fewer lines",
    b"/DW": "1000, the usual width",
    b"/Encoding": "a font that each reader has can be without it",
    b"/Differences": "the font has its usual signs",
    b"/Differences[]": "the font has its usual signs",
    b"/ToUnicode": "the font does not say which letters it has",
    b"/Function": "the colours stand in the content",
    b"/V": "the field is empty",
    b"/AP": "PDFium makes the look of a field. Without a value nobody knows that it had a picture",
    b"/Ff": "a field without special rules",
    b"/MaxLen": "a field without special rules",
    b"/Q": "the text begins on the left",
    b"/Opt": "a list can be empty",
    b"/Opt[]": "a list can be shorter",
    b"/TI": "the list begins with its first line",
    b"/DA": "the form says it for each field",
    b"/MK": "the field has no colour, no turn and no text",
    b"/BG": "the field has no colour",
    b"/BG[]": "another number of colours is another kind of colour",
    b"/BC": "the field has no frame, or the colour behind a mask is black",
    b"/R": "the field is not turned",
    b"/TP": "the button shows only its text",
    b"/I": "the button has no picture",
    b"/IF": "the picture of the button has its usual place",
    b"/A": "the picture of the button has its usual place",
}
# The font then has no usual signs. So in a file with drawn letters these are no exceptions.
NOT_OF_DRAWN_LETTERS = {b"/Differences", b"/Differences[]", b"/Encoding"}
# The name that leads to a content, when the content can be shorter and nobody can see it.
CAN_BE_SHORTER = {
    b"/CIDToGIDMap": "a map can leave out the last letters",
}
# What nobody can see in one file, with the reason. Without it, the file is another good one.
NOT_SEEN = {
    "fields": {
        "14 /Opt in a list": "then it is one choice that shows its second text",
    },
    "colours between corners": {
        "21 content cut before the packing": "a gradient can have fewer triangles",
    },
    "LZW with the difference to the pixel before": {
        "10 /DecodeParms gone": "the size is the same, only the pixels are others",
        "10 /DecodeParms null": "the same as gone",
        "10 /DecodeParms/Columns cut behind": "the same, without the predictor",
        "10 /DecodeParms/Predictor gone": "the same",
    },
    "font whose letters have other names": {
        f"20 /Differences[{at}] other kind": "a number there begins another row of signs"
        for at in (2, 3, 4)
    },
    "JPEG 2000 with a table of colours": {
        "10 /ColorSpace gone": "a JPEG 2000 can say its colours itself",
    },
    "JPEG 2000 with an ink": {
        "10 /ColorSpace gone": "a JPEG 2000 can say its colours itself",
    },
}
_used: set[bytes] = set()
_spent: list[float] = []


class Change(NamedTuple):
    """ "gone": the entries that are no more there. "/Name[]" stands for a part of a list."""

    what: str
    value: Value
    gone: frozenset[bytes] = frozenset()
    copied: Value = None  # what stood in the place that now leads to a copy


def _with(value: Any, keys: tuple[Any, ...], change: Callable[[Any, Any], Any]) -> Any:
    """A copy of the value, in which one list or dictionary deep inside is another one."""
    if len(keys) == 1:
        return change(value, keys[0])
    inner = _with(value[keys[0]], keys[1:], change)
    if isinstance(value, list):
        return [*value[: keys[0]], inner, *value[keys[0] + 1 :]]
    return value | {keys[0]: inner}


def _put(new: Value) -> Callable[[Any, Any], Any]:
    def change(whole: Any, key: Any) -> Any:
        if isinstance(whole, list):
            return [*whole[:key], new, *whole[key + 1 :]]
        return whole | {key: new}

    return change


def _without(whole: Any, key: Any) -> Any:
    if isinstance(whole, list):
        return [*whole[:key], *whole[key + 1 :]]
    return {name: one for name, one in whole.items() if name != key}


def _cut(whole: Any, key: Any) -> Any:
    if isinstance(whole, list):
        return whole[: key + 1]
    names = list(whole)
    return {name: whole[name] for name in names[: names.index(key) + 1]}


def _entries(value: Any, above: tuple[Any, ...] = ()) -> Iterator[tuple[tuple[Any, ...], Any]]:
    if isinstance(value, dict):
        keys: list[Any] = list(value)
    elif isinstance(value, list):
        last = len(value) - 1
        keys = [*range(len(value))] if last < SHORT else [0, last // 2, last]
    else:
        return
    for key in keys:
        yield (*above, key), value[key]
        yield from _entries(value[key], (*above, key))


def _changes(value: Value, above: bytes) -> Iterator[Change]:
    """The name above leads to this object. It counts for the items of a list."""
    for keys, old in _entries(value):
        where = "".join(one.decode() if isinstance(one, bytes) else f"[{one!r}]" for one in keys)
        name = next((one for one in reversed(keys) if isinstance(one, bytes)), above)
        is_list = isinstance(keys[-1], int)
        gone = frozenset([name + b"[]" if is_list else name])
        yield Change(f"{where} gone", _with(value, keys, _without), gone)
        yield Change(f"{where} null", _with(value, keys, _put(b"null")))
        yield Change(f"{where} nowhere", _with(value, keys, _put(NOWHERE)))
        yield Change(f"{where} other kind", _with(value, keys, _put(_other(old))))
        yield Change(f"{where} in a list", _with(value, keys, _put([old])))
        if isinstance(old, list) and old:
            yield Change(f"{where} empty", _with(value, keys, _put([])), gone)
        if isinstance(old, list) and len(old) == 1:
            yield Change(f"{where} out of its list", _with(value, keys, _put(old[0])))
        if not isinstance(old, Ref):
            yield Change(f"{where} same", _with(value, keys, _put(COPY)), copied=old)
        holder: Any = value
        for one in keys[:-1]:
            holder = holder[one]
        lost = [*holder][keys[-1] + 1 :] if is_list else [*holder][[*holder].index(keys[-1]) + 1 :]
        if lost:
            gone = gone if is_list else frozenset(lost)
            yield Change(f"{where} cut behind", _with(value, keys, _cut), gone)


def _other(old: Value) -> Value:
    """A name for a number, and a number for all others."""
    return b"/TEST" if isinstance(old, bytes) and old[:1] in b"+-.0123456789" else b"7"


class GoodFile:
    """The objects that the page reaches, and the whole file with one of them changed."""

    def __init__(self, content: bytes) -> None:
        target = io.BytesIO()
        PdfDocument(content).save(target)
        copy = PdfCopy(target.getvalue())
        self._data: dict[int, bytes] = {}
        self._drawings: set[int] = set()  # content that says what to draw
        self._parts: dict[int, bytes] = {}
        self.values: dict[int, Value] = {}
        self.names: dict[int, bytes] = {}
        root = copy.end[b"/Root"]
        todo: list[tuple[Value, bytes]] = [(root, b"/Root")]
        while todo:
            one, name = todo.pop()
            if isinstance(one, Ref) and one not in self.values:
                value, start = copy._find(one)
                self.values[one], self.names[one] = value, name
                if start is not None and isinstance(value, dict):
                    self._data[one] = copy.content[start:][: copy.number(value[b"/Length"])]
                    if name == b"/Contents" or {b"/BBox", b"/PatternType"} & value.keys():
                        self._drawings.add(one)
                self._parts[one] = self._written(one, value)
                todo.append((value, name))
            elif isinstance(one, list):
                todo += [(part, name) for part in one]
            elif isinstance(one, dict):
                if name == b"/CharProcs":
                    self._drawings.update(part for part in one.values() if isinstance(part, Ref))
                todo += [(part, key) for key, part in one.items()]
        assert isinstance(root, Ref)
        self._end = f"/Root {root} 0 R"

    def has_content(self, number: int) -> bool:
        return number in self._data

    def has_drawn_letters(self) -> bool:
        return any(isinstance(one, dict) and b"/CharProcs" in one for one in self.values.values())

    def shorter(self, number: int) -> Iterator[tuple[str, bytes]]:
        """Less content. What is packed is packed again, so that nobody sees it at the packing."""
        value, data = self.values[number], self._data.get(number)
        if not isinstance(value, dict) or data is None:
            return
        name = self.names[number]
        if number in self._drawings or name in CAN_BE_SHORTER:
            return
        yield "content gone", b""
        yield "content cut", data[: len(data) // 2]
        if value.get(b"/Filter") == b"/FlateDecode":
            whole = zlib.decompressobj().decompress(data)
            yield "content cut before the packing", zlib.compress(whole[: len(whole) // 2])

    def _written(self, number: int, value: Value, data: bytes | None = None) -> bytes:
        data = self._data.get(number) if data is None else data
        if data is None:
            return value_of(value)
        if isinstance(value, dict) and data != self._data[number]:
            value = value | {b"/Length": b"%d" % len(data)}
        return value_of(value) + b"\nstream\n" + data + b"\nendstream"

    def changed(
        self, number: int, value: Value, old: Value = None, data: bytes | None = None
    ) -> bytes:
        part = self._written(number, value, data)
        more = {} if old is None else {int(COPY): value_of(old)}
        return file(self._parts | {number: part} | more, self._end)


def _picture(path: Path, content: bytes) -> bytes | None:
    path.write_bytes(content)
    try:
        return image_worker._drawn(str(path), 1, None, 10_000_000, SIDE)[0].tobytes()
    except Exception:  # The worker then says "file_damaged", and nobody sees a page.
        return None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("name", ALL)
def test_each_change_of_a_good_file_is_harmless_or_found(
    name: str, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    def found(*_: object) -> None:
        raise Broken

    # A page with a grey box says that a part is missing, so the fault is found. No test draws it here.
    monkeypatch.setattr(grey_box, "draw", found)
    begin = time.monotonic()
    path, good = tmp_path / "1", GoodFile(ALL[name])
    look = lost_parts.check
    first = next(iter(good.values))
    picture = _picture(path, good.changed(first, good.values[first]))
    assert picture is not None, "the check refuses the good file"

    def is_missed(content: bytes) -> bool:
        monkeypatch.setattr(lost_parts, "check", lambda document, page, before: None)
        other = _picture(path, content)
        monkeypatch.setattr(lost_parts, "check", look)
        return other not in (None, picture) and _picture(path, content) is not None

    can_be_gone = CAN_BE_GONE.keys() - (NOT_OF_DRAWN_LETTERS if good.has_drawn_letters() else set())
    count, missed = 0, []
    for number, value in good.values.items():
        for what, data in good.shorter(number):
            count += 1
            if is_missed(good.changed(number, value, data=data)):
                missed.append(f"{number} {what}")
        for change in _changes(value, good.names[number]):
            count += 1
            if not is_missed(good.changed(number, change.value, change.copied)):
                continue
            _used.update(change.gone & can_be_gone)
            if not change.gone & can_be_gone:
                missed.append(f"{number} {change.what}")
    _spent.append(time.monotonic() - begin)
    MEASURED.append(f"{count} changes of {name}: {_spent[-1]:.1f} s, {len(missed)} missed")
    not_seen = NOT_SEEN.get(name.split(", ")[0], {}).keys()
    assert not not_seen - {*missed}, "an old entry in the list could hide a new fault"
    missed = [one for one in missed if one not in not_seen]
    if missed:
        pytest.fail("not found: " + "; ".join(missed))
    assert sum(_spent) < LIMIT


@pytest.mark.covers("FR-22")
def test_each_exception_is_needed() -> None:
    """An old entry in the list could hide a new fault."""
    # Somebody can start the test for only one file. Then nobody can say it.
    assert len(_spent) < len(ALL) or CAN_BE_GONE.keys() == _used
