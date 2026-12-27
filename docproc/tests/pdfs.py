"""Makes small PDF files by hand, also bad ones that no library would write."""

import hashlib
import zlib
from collections.abc import Mapping, Sequence

WIDTH, HEIGHT = 595, 842

# The characters A and B are two marks for a letter: one above it and one below it.
_MARKS = b"""/CIDInit /ProcSet findresource begin 12 dict begin begincmap
/CMapName /TEST def /CMapType 2 def
1 begincodespacerange <00> <ff> endcodespacerange
2 beginbfchar <41> <0301> <42> <0323> endbfchar
endcmap end end"""

# Objects that each file has, by their number. 1 is the catalogue, 2 the list of pages.
_FONT, _MARK_FONT, _MARK_NAMES, _DOT, _PAGE = 3, 4, 5, 6, 7
OWN = 10  # the first number for the objects of a test


def stream(data: bytes, words: str = "") -> bytes:
    return b"<< %s /Length %d >>\nstream\n%s\nendstream" % (words.encode(), len(data), data)


def text(x: float, y: float, words: str, *, size: float = 10, turn: str = "1 0 0 1") -> bytes:
    """One line. "turn" is the first part of the text matrix."""
    return f"BT /F {size} Tf {turn} {x} {y} Tm ({words}) Tj ET\n".encode("cp1252")


def letters(x: float, y: float, words: str, turn: str = "1 0 0 1") -> bytes:
    """Each letter is a text of its own, with the width of Courier. Some programs write like this."""
    across, up, *_ = map(int, turn.split())
    return b"".join(
        text(x + 6 * at * across, y + 6 * at * up, one, turn=turn)
        for at, one in enumerate(words)
        if one != " "
    )


def pdf(
    content: bytes,
    page: str = "",
    objects: Mapping[int, bytes] | None = None,
    forms: Sequence[int] = (),
) -> bytes:
    """One page. "page" has more entries for it, and "forms" the numbers of objects to draw."""
    names = " ".join(f"/X{number} {number} 0 R" for number in (_DOT, *forms))
    resources = (
        f"/Resources << /Font << /F {_FONT} 0 R /M {_MARK_FONT} 0 R >> /XObject << {names} >> >>"
    )
    parts = {
        1: b"<< /Type /Catalog /Pages 2 0 R >>",
        2: f"<< /Type /Pages /Count 1 /Kids [{_PAGE} 0 R] /MediaBox [0 0 {WIDTH} {HEIGHT}] >>".encode(),
        _FONT: b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
        _MARK_FONT: b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /FirstChar 65 /LastChar 66"
        b" /Widths [0 0] /ToUnicode %d 0 R >>" % _MARK_NAMES,
        _MARK_NAMES: stream(_MARKS),
        _DOT: stream(
            b"\0",
            "/Type /XObject /Subtype /Image /Width 1 /Height 1 /BitsPerComponent 8 /ColorSpace /DeviceGray",
        ),
        _PAGE: f"<< /Type /Page /Parent 2 0 R /Contents {_PAGE + 1} 0 R {resources} {page} >>".encode(),
        _PAGE + 1: stream(content),
        **(objects or {}),
    }
    return file(parts)


def form(content: bytes, draws: int, matrix: str = "1 0 0 1 0 0") -> bytes:
    """A part of a page that can be drawn many times. It draws the object "draws"."""
    return stream(
        content,
        f"/Type /XObject /Subtype /Form /BBox [-10000 -10000 10000 10000] /Matrix [{matrix}]"
        f" /Resources << /XObject << /X{draws} {draws} 0 R >> >>",
    )


def pages(count: int, kids: int | None = None, page: str = "", more: str = "") -> bytes:
    """A file with "count" pages without text. All are one object, so it stays small."""
    row = "3 0 R " * (count if kids is None else kids)
    return file(
        {
            1: f"<< /Type /Catalog /Pages 2 0 R {more} >>".encode(),
            2: f"<< /Type /Pages /Count {count} /Kids [{row}] /MediaBox [0 0 100 100] >>".encode(),
            3: f"<< /Type /Page /Parent 2 0 R {page} >>".encode(),
        }
    )


def with_password(
    user: bytes, kids: int = 1, inside: bytes = b"", words: str = "", *, numbered: bool = True
) -> bytes:
    """A page that is locked with RC4 and 40 bits, the oldest way. The owner has another password.

    "inside" is the locked content of one more object with these words. Not "numbered": the file has no /ID. PDFium opens
    it, but ClamAV does not unlock it.
    """
    number, rights = (
        b"TEST-number-0001" if numbered else b"",
        (-4).to_bytes(4, "little", signed=True),
    )
    owner = _rc4(_md5(_padded(b"TEST-owner"))[:5], _padded(user))
    key = _md5(_padded(user) + owner + rights + number)[:5]
    lock = f"/Filter /Standard /V 1 /R 2 /P -4 /O <{owner.hex()}> /U <{_rc4(key, _PADDING).hex()}>"
    return file(
        {
            1: b"<< /Type /Catalog /Pages 2 0 R >>",
            2: b"<< /Type /Pages /Count 1 /Kids [%s] /MediaBox [0 0 100 100] >>"
            % (b"3 0 R " * kids),
            3: b"<< /Type /Page /Parent 2 0 R >>",
            4: f"<< {lock} >>".encode(),
            5: stream(_rc4(_md5(key + b"\x05\0\0\0\0")[:10], inside), words),
        },
        "/Encrypt 4 0 R" + (f" /ID [<{number.hex()}> <{number.hex()}>]" if numbered else ""),
    )


def with_locked_attachments(number: int) -> bytes:
    """Only the attachments are locked. PDFium asks for no password. "number" is the kind of the lock."""
    lock = (
        f"/Filter /Standard /V 4 /R {number} /Length 128 /P -4 /O <{'00' * 32}> /U <{'00' * 32}>"
        " /CF << /StdCF << /CFM /V2 /Length 16 >> >> /StmF /Identity /StrF /Identity /EFF /StdCF"
    )
    return file(
        {
            1: b"<< /Type /Catalog /Pages 2 0 R >>",
            2: b"<< /Type /Pages /Count 1 /Kids [3 0 R] /MediaBox [0 0 100 100] >>",
            3: b"<< /Type /Page /Parent 2 0 R >>",
            4: f"<< {lock} >>".encode(),
        },
        "/Encrypt 4 0 R /ID [<00> <00>]",
    )


def with_packed_objects(kids: int, spaces: int = 0) -> bytes:
    """A file whose list says one page. All its objects are packed in one stream, with spaces behind."""
    objects = {
        1: b"<< /Type /Catalog /Pages 2 0 R >>",
        2: b"<< /Type /Pages /Count 1 /Kids [%s] /MediaBox [0 0 100 100] >>" % (b"3 0 R " * kids),
        3: b"<< /Type /Page /Parent 2 0 R >>",
    }
    places, content = b"", b""
    for number, part in objects.items():
        places += b"%d %d " % (number, len(content))
        content += part + b" "
    packer = zlib.compressobj(9)
    packed = packer.compress(places + content)
    for _ in range(spaces // 10_000_000):
        packed += packer.compress(b" " * 10_000_000)
    packed += packer.flush()
    words = f"/Type /ObjStm /N {len(objects)} /First {len(places)} /Filter /FlateDecode"
    data = b"%PDF-1.7\n"
    first = len(data)
    data += b"4 0 obj\n%s\nendobj\n" % stream(packed, words)
    second = len(data)
    # Kind, then a place or the number of the stream, then the number in the stream.
    rows = [(0, 0, 0), *((2, 4, at) for at in range(3)), (1, first, 0), (1, second, 0)]
    table = b"".join(bytes([kind]) + at.to_bytes(4, "big") + bytes([no]) for kind, at, no in rows)
    data += b"5 0 obj\n%s\nendobj\n" % stream(table, "/Type /XRef /Size 6 /W [1 4 1] /Root 1 0 R")
    return data + b"startxref\n%d\n%%%%EOF\n" % second


_PADDING = bytes.fromhex("28bf4e5e4e758a4164004e56fffa01082e2e00b6d0683e802f0ca9fe6453697a")


def _padded(password: bytes) -> bytes:
    return (password + _PADDING)[:32]


def _md5(data: bytes) -> bytes:
    return hashlib.md5(data, usedforsecurity=False).digest()


def _rc4(key: bytes, data: bytes) -> bytes:
    state, other = list(range(256)), 0
    for at in range(256):
        other = (other + state[at] + key[at % len(key)]) % 256
        state[at], state[other] = state[other], state[at]
    result, at, other = bytearray(), 0, 0
    for byte in data:
        at = (at + 1) % 256
        other = (other + state[at]) % 256
        state[at], state[other] = state[other], state[at]
        result.append(byte ^ state[(state[at] + state[other]) % 256])
    return bytes(result)


def file(parts: Mapping[int, bytes], more: str = "") -> bytes:
    """The objects with their list. "more" has other entries for the end of the file."""
    data = bytearray(b"%PDF-1.7\n")
    rows = [b"xref\n0 1\n0000000000 65535 f \n"]
    for number, part in sorted(parts.items()):
        rows.append(b"%d 1\n%010d 00000 n \n" % (number, len(data)))
        data += b"%d 0 obj\n%s\nendobj\n" % (number, part)
    begin = len(data)
    data += b"".join(rows)
    data += b"trailer\n<< /Size %d /Root 1 0 R %s >>\nstartxref\n%d\n%%%%EOF\n" % (
        max(parts) + 1,
        more.encode(),
        begin,
    )
    return bytes(data)
