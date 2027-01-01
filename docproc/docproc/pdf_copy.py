"""Reads the objects of a PDF that PDFium has written (part 05, section 6.3).

PDFium writes a file in one plain form: no object is packed, and each has its row in the table at the
end. Only this form is read here. But the values still come from the hostile file. So there is no
recursion, and each length and each count has a limit. Whatever is odd raises Broken.
"""

import base64
import re
import zlib
from collections import defaultdict
from collections.abc import Iterator

_SPACE = rb"\0\t\n\f\r "
_WORD = rb"[^" + _SPACE + rb"()<>\[\]{}/%]"
_TOKEN = re.compile(
    rb"[" + _SPACE + rb"]+|%[^\r\n]*|<<|>>|[\[\]]|/" + _WORD + rb"*|<[0-9A-Fa-f]*>|\("
    rb"|\d+ \d+ R\b|" + _WORD + rb"+"
)
_NAME = re.compile(rb"/" + _WORD + rb"*")
# A remark can stand between two words. The limits keep a hostile content fast.
_GAP = rb"(?:[" + _SPACE + rb"]++|%[^\r\n]{0,200}+[\r\n]){1,9}+"
# No sign is found: behind the last gap that counts there is one more. Nobody can say what the name is for.
_DRAWN = re.compile(
    rb"(/" + _WORD + rb"*+)(?:" + _GAP + rb"(?:[-+.0-9]++" + _GAP + rb")?"
    rb"(?:(Do|Tf|scn|SCN|gs|cs|CS|sh)\b|[" + _SPACE + rb"%])|%[^\r\n]{201})"
)
_LIST_OF = {
    b"Do": b"/XObject",
    b"Tf": b"/Font",
    b"scn": b"/Pattern",
    b"SCN": b"/Pattern",
    b"gs": b"/ExtGState",
    b"cs": b"/ColorSpace",
    b"CS": b"/ColorSpace",
    b"sh": b"/Shading",
}
_IN_TEXT = re.compile(rb"[()\\]")
_ESCAPED = re.compile(rb"\\.", re.DOTALL)
_HEX = re.compile(rb"#([0-9A-Fa-f]{2})")
_TABLE = re.compile(rb"\s*(\d+) (\d+)\s*?\r?\n")
_START = re.compile(rb"\s*(\d+) \d+ obj\b")
_STREAM = re.compile(rb"\s*stream\r?\n")
_ROW = 20
# Bytes of all content and font files of one page. The largest content of 845 public pages has 3.4 MB.
MAX_CONTENT = 64_000_000
FLATE = (b"/FlateDecode", b"/Fl")
_STEP = 65_536
_MAX_DEPTH = 100
_MAX_HOPS = 10
# The head of Deflate, when the PDF does not say that the content is packed. PDFium draws nothing then.
_STILL_PACKED = re.compile(rb"x[\x01^\x9c\xda]|[Hh]\x89|X\x85")
_FLUSHED = b"\0\0\xff\xff"
_END = b"\x03\0"


class Broken(Exception):
    """A part of the file is missing, breaks, or cannot be checked."""


class BrokenPicture(Broken):
    """Only the pixels of one picture break. What the PDF says about it is good."""


class Ref(int):
    """The number of another object."""


type Value = bytes | Ref | list["Value"] | dict[bytes, "Value"] | None


def plain(name: bytes) -> bytes:
    """A name can be written in more than one way: /A is also /#41."""
    return _HEX.sub(lambda found: bytes([int(found[1], 16)]), name)


def written(value: Value) -> bytes:
    """The value as a PDF writes it. It has no more levels than read() takes."""
    if isinstance(value, Ref):
        return b"%d 0 R" % value
    if isinstance(value, list):
        return b"[%s]" % b" ".join(map(written, value))
    if isinstance(value, dict):
        return b"<<%s>>" % b" ".join(written(one) for pair in value.items() for one in pair)
    if value is None:
        return b"null"
    if value[:1] == b"/":
        return b"/" + b"".join(b"#%02x" % one for one in value[1:])
    return value + b")" if value[:1] == b"(" else value


def signs(text: Value) -> bytes:
    """What is in a text, in one of the two forms in which PDFium writes it."""
    if not isinstance(text, bytes) or text[:1] not in (b"(", b"<"):
        raise Broken
    if text[:1] == b"(":
        return _ESCAPED.sub(lambda found: found[0][1:], text[1:])
    digits = text[1:-1]
    return bytes.fromhex((digits + b"0" * (len(digits) % 2)).decode("ascii"))


def names_in(content: bytes) -> tuple[set[bytes], dict[bytes, set[bytes]]]:
    """All names in what a page draws, and for each list those that must be in it."""
    every = {plain(one) for one in set(_NAME.findall(content))}
    drawn: dict[bytes, set[bytes]] = defaultdict(set)
    for name, sign in set(_DRAWN.findall(content)):
        if not sign:
            raise Broken
        drawn[_LIST_OF[sign]].add(plain(name))
    return every, drawn


def read(data: bytes, at: int) -> tuple[Value, int]:
    """One value, and the place behind it. A text keeps its "(", so it is never taken for a name."""
    open_ones: list[tuple[bytes, list[Value]]] = []
    while True:
        token = _TOKEN.match(data, at)
        if token is None or len(open_ones) > _MAX_DEPTH:
            raise Broken
        word, at = token[0], token.end()
        value: Value
        if word[0] in b"\0\t\n\f\r %":
            continue
        if word in (b"<<", b"["):
            open_ones.append((word, []))
            continue
        if word in (b">>", b"]"):
            value = _closed(word, open_ones)
        elif word == b"(":
            value, at = _text(data, at)
        elif word[:1] == b"/":
            value = plain(word)
        else:
            value = Ref(word.split()[0]) if word.endswith(b" R") else word
        if not open_ones:
            return value, at
        open_ones[-1][1].append(value)


def _closed(word: bytes, open_ones: list[tuple[bytes, list[Value]]]) -> Value:
    kind, items = open_ones.pop() if open_ones else (b"", [])
    if kind == b"[" and word == b"]":
        return items
    keys = [key for key in items[::2] if isinstance(key, bytes)]
    if kind != b"<<" or word != b">>" or len(keys) * 2 != len(items):
        raise Broken
    return dict(zip(keys, items[1::2], strict=True))


def _text(data: bytes, start: int) -> tuple[bytes, int]:
    depth, at = 1, start
    while depth:
        sign = _IN_TEXT.search(data, at)
        if sign is None:
            raise Broken
        at = sign.end() + (sign[0] == b"\\")
        depth += {b"(": 1, b")": -1}.get(sign[0], 0)
    return b"(" + data[start : at - 1], at


class PdfCopy:
    def __init__(self, content: bytes) -> None:
        self.content = content
        self._known: dict[int, tuple[Value, int | None]] = {}
        self._places: dict[int, int] = {}
        self.good: set[tuple[Ref, str]] = set()  # what pdf_shapes has seen
        self.table = int(content[content.rindex(b"startxref") :].split()[1])
        at = self.table + len(b"xref")
        while part := _TABLE.match(content, at):
            first, count, at = int(part[1]), int(part[2]), part.end()
            if at + count * _ROW > len(content):
                raise Broken
            for number in range(first, first + count):
                if content[at + 17 : at + 18] == b"n":
                    self._places[number] = int(content[at : at + 10])
                at += _ROW
        self.end = self.words(read(content, content.index(b"trailer", at) + len(b"trailer"))[0])
        self.free = max(self._places, default=0) + 1

    def get(self, value: Value) -> Value:
        """The value itself, also when the file names only its object. Broken: it has no such object."""
        found = self._find(value)[0]
        if isinstance(value, Ref) and found in (None, b"null"):
            raise Broken
        return found

    def words(self, value: Value) -> dict[bytes, Value]:
        """The entries. Without a value there are none."""
        found = self.get(value)
        if found is None:
            return {}
        if not isinstance(found, dict):
            raise Broken
        return found

    def items(self, value: Value) -> list[Value]:
        """One value counts as a list of one."""
        found = self.get(value)
        if found is None:
            return []
        return found if isinstance(found, list) else [value]

    def number(self, value: Value) -> int:
        found = self.get(value)
        if not isinstance(found, bytes) or not found.isdigit() or len(found) > 10:
            raise Broken
        return int(found)

    def decimal(self, value: Value) -> float:
        found = self.get(value)
        try:
            return float(found) if isinstance(found, bytes) else 0
        except ValueError as error:
            raise Broken from error

    def filters(self, words: dict[bytes, Value]) -> list[Value]:
        return [self.get(one) for one in self.items(words.get(b"/Filter"))]

    def packings(self, words: dict[bytes, Value]) -> list[dict[bytes, Value]]:
        """The words for each filter. "null" stands for a filter that needs none."""
        every = self.items(words.get(b"/DecodeParms"))
        return [{} if one == b"null" else self.words(one) for one in every]

    def is_stream(self, value: Value) -> bool:
        return self._find(value)[1] is not None

    def unpacked(self, value: Value, room: int) -> bytes:
        """The whole content of an object, but never more than "room" bytes."""
        data, last = self.packed(value, room)
        if any(one.get(b"/Predictor", b"1") != b"1" for one in self.packings(self.words(value))):
            raise Broken
        if last in FLATE:
            data = _inflated(data, room)
        elif last is not None:
            raise Broken
        if len(data) > room or _STILL_PACKED.match(data):
            raise Broken
        return data

    def packed(self, value: Value, room: int) -> tuple[bytes, Value]:
        """The bytes for the last filter, and its name. None: a text form or nothing was the last."""
        words, start = self._find(value)
        if start is None or not isinstance(words, dict):
            raise Broken
        data = self.content[start : start + self.number(words.get(b"/Length"))]
        filters = self.filters(words)
        for at, name in enumerate(filters, 1):
            # Some programs forget the end of a text form. Then the next form shows if it is cut.
            is_last = at == len(filters)
            if name in (b"/ASCII85Decode", b"/A85"):
                data = _from_text(data, b"~>", needs_end=is_last)
            elif name in (b"/ASCIIHexDecode", b"/AHx"):
                data = _from_text(data, b">", needs_end=is_last)
            elif is_last:
                return data, name
            elif name in FLATE:
                data = _inflated(data, room)
            else:
                raise Broken
        return data, None

    def _find(self, value: Value) -> tuple[Value, int | None]:
        start = None
        for _ in range(_MAX_HOPS):
            if not isinstance(value, Ref):
                return value, start
            if value not in self._known:
                self._known[value] = self._read(value)
            value, start = self._known[value]
        raise Broken

    def _read(self, number: int) -> tuple[Value, int | None]:
        if number not in self._places:
            return None, None
        head = _START.match(self.content, self._places[number])
        if head is None or int(head[1]) != number:
            raise Broken
        value, at = read(self.content, head.end())
        stream = _STREAM.match(self.content, at)
        return value, stream.end() if stream else None


def _inflated(data: bytes, room: int) -> bytes:
    """All of it, or Broken. PDFium shows what came before the break and says nothing."""
    parts, size = [], 0
    for part in _pieces(data, None):
        size += len(part)
        if size > room:
            raise Broken
        parts.append(part)
    return b"".join(parts)


def check_inflated(data: bytes, size: int, more: int) -> None:
    """Broken: a picture has less than "size" bytes, far more, or they break. It keeps no pixel."""
    seen = 0
    for part in _pieces(data, size):
        seen += len(part)
        if seen > size + more:
            raise Broken


def _pieces(data: bytes, enough: int | None) -> Iterator[bytes]:
    """The content in small parts. It must have its end, or as many bytes as are enough."""
    if len(data) < 2 or data[0] & 15 != 8 or data[1] & 32 or int.from_bytes(data[:2]) % 31:
        raise Broken
    # Without the check of the library: some good files are cut inside of their check sum.
    unpacker = zlib.decompressobj(-15)
    seen, check, end = 0, 1, len(data)
    try:
        for at in range(2, len(data), _STEP):
            rest = data[at : at + _STEP]
            while rest and not unpacker.eof:
                part = unpacker.decompress(rest, _STEP)
                rest = unpacker.unconsumed_tail
                seen, check = seen + len(part), zlib.adler32(part, check)
                yield part
            if unpacker.eof:
                end = min(at + _STEP, len(data)) - len(unpacker.unused_data)
                break
        if not unpacker.eof:
            # Some programs send all of it, but not the word for the end. It fits only between two parts.
            flushed = enough is None and data.endswith(_FLUSHED)
            part = unpacker.decompress(_END if flushed else b"") + unpacker.flush()
            seen, check = seen + len(part), zlib.adler32(part, check)
            yield part
    except zlib.error as error:
        raise Broken from error
    if seen < enough if enough is not None else not unpacker.eof:
        raise Broken
    said = data[end : end + 4]
    # Some programs write 0. No content has this check sum.
    if unpacker.eof and len(said) == 4 and int.from_bytes(said) not in (0, check):
        raise Broken


def _from_text(data: bytes, end: bytes, *, needs_end: bool) -> bytes:
    text, found, _ = data.partition(end)
    try:
        if needs_end and not found:
            raise Broken
        if end == b"~>":
            return base64.a85decode(text.strip().removeprefix(b"<~"), ignorechars=b"\0\t\n\f\r ")
        digits = b"".join(text.replace(b"\0", b"").split())
        return bytes.fromhex((digits + b"0" * (len(digits) % 2)).decode("ascii"))
    except ValueError as error:
        raise Broken from error
