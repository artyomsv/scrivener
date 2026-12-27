"""Reads the objects of a PDF that PDFium has written (part 05, section 6.3).

PDFium writes a file in one plain form: no object is packed, and each has its row in the table at the
end. Only this form is read here. But the values still come from the hostile file. So there is no
recursion, and each length and each count has a limit. Whatever is odd raises Broken.
"""

import base64
import re
import zlib

_SPACE = rb"\0\t\n\f\r "
_WORD = rb"[^" + _SPACE + rb"()<>\[\]{}/%]"
_TOKEN = re.compile(
    rb"[" + _SPACE + rb"]+|%[^\r\n]*|<<|>>|[\[\]]|/" + _WORD + rb"*|<[0-9A-Fa-f]*>|\("
    rb"|\d+ \d+ R\b|" + _WORD + rb"+"
)
_NAME = re.compile(rb"/" + _WORD + rb"*")
_DRAWN = re.compile(rb"(/" + _WORD + rb"*)[" + _SPACE + rb"]+Do\b")
_IN_TEXT = re.compile(rb"[()\\]")
_HEX = re.compile(rb"#([0-9A-Fa-f]{2})")
_TABLE = re.compile(rb"\s*(\d+) (\d+)\s*?\r?\n")
_START = re.compile(rb"\s*(\d+) \d+ obj\b")
_STREAM = re.compile(rb"\s*stream\r?\n")
_ROW = 20
_MAX_DEPTH = 100
_MAX_HOPS = 10
_FLUSHED = b"\0\0\xff\xff"
_END = b"\x03\0"


class Broken(Exception):
    """A part of the file is missing, breaks, or cannot be checked."""


class Ref(int):
    """The number of another object."""


type Value = bytes | Ref | list["Value"] | dict[bytes, "Value"] | None


def plain(name: bytes) -> bytes:
    """A name can be written in more than one way: /A is also /#41."""
    return _HEX.sub(lambda found: bytes([int(found[1], 16)]), name)


def names_in(content: bytes) -> tuple[set[bytes], set[bytes]]:
    """All names in what a page draws, and those that it draws as a picture or a part."""
    every = {plain(one) for one in set(_NAME.findall(content))}
    return every, {plain(one) for one in set(_DRAWN.findall(content))}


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
        """The value itself, also when the file names only its object. None: it is not there."""
        return self._find(value)[0]

    def words(self, value: Value) -> dict[bytes, Value]:
        """The entries. Nothing there is the same as no entry."""
        found = self.get(value)
        if found is None or found == b"null":
            return {}
        if not isinstance(found, dict):
            raise Broken
        return found

    def items(self, value: Value) -> list[Value]:
        """One value counts as a list of one."""
        found = self.get(value)
        if found is None or found == b"null":
            return []
        return found if isinstance(found, list) else [value]

    def number(self, value: Value) -> int:
        found = self.get(value)
        if not isinstance(found, bytes) or not found.isdigit() or len(found) > 10:
            raise Broken
        return int(found)

    def filters(self, words: dict[bytes, Value]) -> list[Value]:
        return [self.get(one) for one in self.items(words.get(b"/Filter"))]

    def is_stream(self, value: Value) -> bool:
        return self._find(value)[1] is not None

    def unpacked(self, value: Value, room: int) -> bytes:
        """The whole content of an object, but never more than "room" bytes."""
        words, start = self._find(value)
        if start is None or not isinstance(words, dict):
            raise Broken
        data = self.content[start : start + self.number(words.get(b"/Length"))]
        for one in self.items(words.get(b"/DecodeParms")):
            if self.words(one).get(b"/Predictor", b"1") != b"1":
                raise Broken
        for name in self.filters(words):
            if name in (b"/FlateDecode", b"/Fl"):
                data = _inflated(data, room)
            elif name in (b"/ASCII85Decode", b"/A85"):
                data = _from_text(data, b"~>")
            elif name in (b"/ASCIIHexDecode", b"/AHx"):
                data = _from_text(data, b">")
            else:
                raise Broken
        if len(data) > room:
            raise Broken
        return data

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
    if len(data) < 2 or data[0] & 15 != 8 or data[1] & 32 or int.from_bytes(data[:2]) % 31:
        raise Broken
    # Without the check of the library: some good files are cut inside of their check sum.
    unpacker = zlib.decompressobj(-15)
    try:
        content = unpacker.decompress(data[2:], room + 1)
        if len(content) > room:
            raise Broken
        if not unpacker.eof and data.endswith(_FLUSHED):
            # Some programs send all of it, but not the word for the end. It fits only between two parts.
            content += unpacker.decompress(_END)
    except zlib.error as error:
        raise Broken from error
    if not unpacker.eof:
        raise Broken
    check = unpacker.unused_data[:4]
    if len(check) == 4 and int.from_bytes(check) != zlib.adler32(content):
        raise Broken
    return content


def _from_text(data: bytes, end: bytes) -> bytes:
    text, found, _ = data.partition(end)
    try:
        if not found:
            raise Broken
        if end == b"~>":
            return base64.a85decode(text.strip().removeprefix(b"<~"), ignorechars=b"\0\t\n\f\r ")
        digits = b"".join(text.replace(b"\0", b"").split())
        return bytes.fromhex((digits + b"0" * (len(digits) % 2)).decode("ascii"))
    except ValueError as error:
        raise Broken from error
