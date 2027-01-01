"""T-DOC-18: whatever is changed in a good file, the picture is the same or the check says "not sure".

No person chose these changes. Each object that the page reaches is taken, and each entry of it is
taken away, emptied, led nowhere, led to a copy, given another kind, or is the last one that is left.
"""

import io
import time
from collections.abc import Callable, Iterator
from pathlib import Path
from typing import Any, NamedTuple

import pytest
from pypdfium2 import PdfDocument

from docproc import image_worker, lost_parts
from docproc.pdf_copy import PdfCopy, Ref, Value
from docproc.pdf_copy import written as value_of
from tests.good_files import FILES
from tests.pdfs import file
from tests.samples import MEASURED

LIMIT = 180  # seconds for all files together
SIDE = 300
NOWHERE, COPY = Ref(9_998), Ref(9_999)
# In a longer list only the first, the middle and the last entry are changed.
SHORT = 9

# What the PDF rules allow to be left out. Without it the file is another good file, and nobody can
# see that something is gone (part 05, 6.3, names this).
CAN_BE_GONE = {
    b"/Rotate": "the page is not turned",
    b"/CropBox": "all of the page shows",
    b"/Matrix": "it has its own size",
    b"/Annots": "somebody deleted the note",
    b"/Contents": "a page can have less content",
    b"/Decode": "the colours are not turned",
    b"/BlackIs1": "the colours are not turned",
    b"/SMask": "nothing is see-through",
    b"/Mask": "nothing is see-through",
    b"/ca": "nothing is see-through",
    b"/C": "the note is black, or has no colour",
    b"/BS": "the line has the usual width",
    b"/W": "the line, or the letter, has the usual width",
    b"/InkList": "a pen can have fewer lines",
    b"/DW": "1000, the usual width",
    b"/Encoding": "a font that each reader has can be without it",
    b"/Differences": "the font has its usual signs",
    b"/Function": "the colours stand in the content",
    b"/V": "the field is empty",
    b"/Ff": "a field without special rules",
}
# In place of a wrong look of a field PDFium makes one that shows the same value.
MADE_AGAIN = "/AP"
_used: set[bytes] = set()
_spent: list[float] = []


class Change(NamedTuple):
    """ "gone": the entries that are no more there. Of a list, only its name."""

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
        yield Change(f"{where} gone", _with(value, keys, _without), frozenset([name]))
        yield Change(f"{where} null", _with(value, keys, _put(b"null")))
        yield Change(f"{where} nowhere", _with(value, keys, _put(NOWHERE)))
        yield Change(f"{where} other kind", _with(value, keys, _put(_other(old))))
        if not isinstance(old, Ref):
            yield Change(f"{where} same", _with(value, keys, _put(COPY)), copied=old)
        holder: Any = value
        for one in keys[:-1]:
            holder = holder[one]
        lost = [*holder][keys[-1] + 1 :] if is_list else [*holder][[*holder].index(keys[-1]) + 1 :]
        if lost:
            gone = frozenset([name] if is_list else lost)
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
                    end = start + copy.number(value[b"/Length"])
                    data = copy.content[start:end]
                    self._data[one] = b"\nstream\n" + data + b"\nendstream"
                self._parts[one] = value_of(value) + self._data.get(one, b"")
                todo.append((value, name))
            elif isinstance(one, list):
                todo += [(part, name) for part in one]
            elif isinstance(one, dict):
                todo += [(part, key) for key, part in one.items()]
        assert isinstance(root, Ref)
        self._end = f"/Root {root} 0 R"

    def has_content(self, number: int) -> bool:
        return number in self._data

    def changed(self, number: int, value: Value, old: Value = None) -> bytes:
        part = value_of(value) + self._data.get(number, b"")
        more = {} if old is None else {int(COPY): value_of(old)}
        return file(self._parts | {number: part} | more, self._end)


def _picture(path: Path, content: bytes) -> bytes | None:
    path.write_bytes(content)
    try:
        return image_worker._drawn(str(path), 1, None, 10_000_000, SIDE)[0].tobytes()
    except Exception:  # The worker then says "file_damaged", and nobody sees a page.
        return None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("name", FILES)
def test_each_change_of_a_good_file_is_harmless_or_found(
    name: str, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    begin = time.monotonic()
    path, good = tmp_path / "1", GoodFile(FILES[name])
    look = lost_parts.check
    first = next(iter(good.values))
    picture = _picture(path, good.changed(first, good.values[first]))
    assert picture is not None, "the check refuses the good file"

    count, missed = 0, []
    for number, value in good.values.items():
        for change in _changes(value, good.names[number]):
            count += 1
            content = good.changed(number, change.value, change.copied)
            monkeypatch.setattr(lost_parts, "check", lambda document, page: None)
            other = _picture(path, content)
            monkeypatch.setattr(lost_parts, "check", look)
            if other in (None, picture) or _picture(path, content) is None:
                continue
            is_field = isinstance(value, dict) and b"/FT" in value
            is_made_again = is_field and change.what.startswith(f"{MADE_AGAIN} ")
            _used.update(change.gone & CAN_BE_GONE.keys())
            if not change.gone & CAN_BE_GONE.keys() and not is_made_again:
                missed.append(f"{number} {change.what}")
    _spent.append(time.monotonic() - begin)
    MEASURED.append(f"{count} changes of {name}: {_spent[-1]:.1f} s, {len(missed)} missed")
    if missed:
        pytest.fail("not found: " + "; ".join(missed))
    assert sum(_spent) < LIMIT


@pytest.mark.covers("FR-22")
def test_each_exception_is_needed() -> None:
    """An old entry in the list could hide a new fault."""
    # Somebody can start the test for only one file. Then nobody can say it.
    assert len(_spent) < len(FILES) or CAN_BE_GONE.keys() == _used
