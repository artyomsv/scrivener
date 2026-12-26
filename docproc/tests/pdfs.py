"""Makes small PDF files by hand, also bad ones that no library would write."""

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
    return _file(parts)


def form(content: bytes, draws: int, matrix: str = "1 0 0 1 0 0") -> bytes:
    """A part of a page that can be drawn many times. It draws the object "draws"."""
    return stream(
        content,
        f"/Type /XObject /Subtype /Form /BBox [-10000 -10000 10000 10000] /Matrix [{matrix}]"
        f" /Resources << /XObject << /X{draws} {draws} 0 R >> >>",
    )


def _file(parts: Mapping[int, bytes]) -> bytes:
    data = bytearray(b"%PDF-1.7\n")
    rows = [b"xref\n0 1\n0000000000 65535 f \n"]
    for number, part in sorted(parts.items()):
        rows.append(b"%d 1\n%010d 00000 n \n" % (number, len(data)))
        data += b"%d 0 obj\n%s\nendobj\n" % (number, part)
    begin = len(data)
    data += b"".join(rows)
    data += b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (
        max(parts) + 1,
        begin,
    )
    return bytes(data)
