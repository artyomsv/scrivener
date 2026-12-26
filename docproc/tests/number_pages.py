"""Makes pages with numbers at places of chance. The same seed makes the same page."""

from collections.abc import Iterator
from dataclasses import dataclass
from random import Random

from tests.pdfs import HEIGHT, WIDTH, pdf, text

LINE = "TEST line with more than fifty characters, so that it counts"
NUMBERS = [
    "1",
    "2",
    "12",
    "100",
    "200",
    "0.01",
    "100.00",
    "000.02",
    "-0.03",
    "1'000.00",
    "1'234.56",
]
# Of the size: a digit, a point, the sign for thousands, a minus.
WIDTHS = {
    "Helvetica": (0.556, 0.278, 0.191, 0.333),
    "Times-Roman": (0.5, 0.25, 0.18, 0.333),
    "Courier": (0.6, 0.6, 0.6, 0.6),
}
TURNS = [
    ("1 0 0 1", 0, 0),
    ("0 1 -1 0", WIDTH, 0),
    ("-1 0 0 -1", WIDTH, HEIGHT),
    ("0 -1 1 0", 0, HEIGHT),
]


@dataclass(frozen=True)
class Row:
    label: str
    numbers: list[str]


class _Pen:
    def __init__(self, chance: Random) -> None:
        self.chance = chance
        self.font = chance.choice(list(WIDTHS))
        self.turn, self.left, self.low = chance.choice(TURNS)
        self.content = b""

    def write(self, x: float, y: float, words: str, size: float) -> None:
        a, b, c, d = map(int, self.turn.split())
        place = self.left + a * x + c * y, self.low + b * x + d * y
        self.content += text(*place, words, size=size, turn=self.turn)

    def width(self, words: str) -> float:
        digit, point, thousand, minus = WIDTHS[self.font]
        return sum({".": point, "'": thousand, "-": minus}.get(one, digit) for one in words)

    def number(self, x: float, y: float, words: str, size: float) -> float:
        """As one text, or each sign as a text of its own. Gives the end."""
        for part in [words] if self.chance.random() < 0.7 else words:
            self.write(x, y, part, size)
            x += self.width(part) * size
        return x


def page(seed: int) -> tuple[bytes, list[Row]]:
    chance = Random(seed)
    pen = _Pen(chance)
    size = chance.uniform(5, 14)
    pen.write(40, 560, LINE, 8)
    rows = list(_rows(pen, size, 530))
    font = f"<< /Type /Font /Subtype /Type1 /BaseFont /{pen.font} /Encoding /WinAnsiEncoding >>"
    return pdf(pen.content, "", {3: font.encode()}), rows


def _rows(pen: _Pen, size: float, y: float) -> Iterator[Row]:
    chance = pen.chance
    distance = chance.uniform(1.0, 2.0) * size
    x = 40 + 8 * size
    for at in range(chance.randint(2, 7)):
        row = Row("TEST-" + chr(ord("a") + at), [])
        pen.write(40, y, row.label, size)
        end = x + chance.choice([0, 0, 3 * size])
        for _ in range(chance.randint(1, 4)):
            if end > WIDTH - 10 * size:
                break  # the page ends here
            number = chance.choice(NUMBERS)
            high = size if chance.random() < 0.8 else chance.uniform(size, 2.8 * size)
            end = pen.number(end, y + chance.uniform(-0.05, 0.05) * size, number, high)
            row.numbers.append(number)
            if chance.random() < 0.1:
                pen.write(end, y + 0.33 * high, "2", 0.6 * high)
                end += pen.width("2") * 0.6 * high
                row.numbers.append("2")
            # Half of the gaps are so small that a person must look two times.
            end += chance.choice([chance.uniform(0.06, 0.6), chance.uniform(0.6, 6)]) * high
        yield row
        y -= distance


def odd_page(kind: str, seed: int) -> tuple[bytes, list[Row]]:
    """A number that only a person can read, or lines at the side. No text must say another number."""
    chance = Random(f"{kind} {seed}")
    pen = _Pen(chance)
    size = chance.uniform(6, 12)
    pen.turn, pen.left, pen.low = TURNS[0]
    pen.write(40, 780, LINE, 8)
    pen.write(40, 760, LINE, 8)
    parts = {"cents": _cents, "boxes": _boxes, "side": _side, "layers": _layers}[kind](pen, size)
    rows = [row for row, _ in parts]
    pieces = [piece for _, some in parts for piece in some]
    if chance.random() < 0.5:
        chance.shuffle(pieces)  # a file can have its texts in any order
    if kind in ("side", "layers"):
        pen.turn, pen.left, pen.low = chance.choice(TURNS[1:])
    for piece in pieces:
        pen.write(*piece)
    font = f"<< /Type /Font /Subtype /Type1 /BaseFont /{pen.font} /Encoding /WinAnsiEncoding >>"
    return pdf(pen.content, "", {3: font.encode()}), rows


type _Pieces = list[tuple[float, float, str, float]]


def _cents(pen: _Pen, size: float) -> list[tuple[Row, _Pieces]]:
    """Two small digits, as high as the large ones or below them."""
    chance = pen.chance
    number, part = chance.choice(["1", "100", "1'234"]), chance.uniform(0.5, 0.8)
    high = chance.choice([0, 0.7 * (1 - part), 0.7 * (1 - part) + 0.1]) * size
    end = 200 + (pen.width(number) + chance.uniform(0, 0.4)) * size
    pieces = [
        (40, 500, "TEST-a", size),
        (200, 500, number, size),
        (end, 500 + high, chance.choice(["50", ".50"]), part * size),
    ]
    return [(Row("TEST-a", [number + ".50"]), pieces)]


def _boxes(pen: _Pen, size: float) -> list[tuple[Row, _Pieces]]:
    """Each sign in the middle of its box."""
    chance = pen.chance
    number, step = (
        chance.choice(["12", "-12", "123", "1234.50", "-250.00"]),
        chance.uniform(0.85, 3) * size,
    )
    pieces: _Pieces = [(40, 500, "TEST-a", size)]
    for at, sign in enumerate(number):
        pieces.append((200 + at * step - pen.width(sign) * size / 2, 500, sign, size))
    return [(Row("TEST-a", [number]), pieces)]


def _side(pen: _Pen, size: float) -> list[tuple[Row, _Pieces]]:
    chance = pen.chance
    parts = []
    for at in range(chance.randint(1, 3)):
        label, y = "TEST-" + "abc"[at], 300 - 1.5 * at * size
        first, second = chance.choice(NUMBERS[2:5]), chance.choice(NUMBERS[2:7])
        gap = chance.choice([0, 0.1, chance.uniform(0.2, 1), 3])
        end = 200 + (pen.width(first) + gap) * size
        pieces = [(100, y, label, size), (200, y, first, size), (end, y, second, size)]
        # Nobody sees that numbers without a gap are two.
        parts.append((Row(label, [first, second] if gap else [first + second]), pieces))
    return parts


def _layers(pen: _Pen, size: float) -> list[tuple[Row, _Pieces]]:
    """Two numbers on one place. Nobody can read them, so no text is right."""
    x = 200 + pen.chance.uniform(0, 0.8) * size
    pieces: _Pieces = [
        (100, 300, "TEST-a", size),
        (200, 300, "123.00", size),
        (x, 300, "450.00", size),
    ]
    return [(Row("TEST-a", ["TEST"]), pieces)]


def heap_page(numbers: int) -> bytes:
    """Two lines with all their numbers on one place. Each is a text of its own.

    The numbers of one line end where those of the other line begin. So each could touch each.
    """
    width = 11.12  # of two digits
    lines = (
        text(300 - width * (at % 2) + at % 7 / 1000, 500 - 12 * (at % 2), str(10 + at % 90))
        for at in range(numbers)
    )
    return pdf(text(40, 780, LINE, size=8) + b"".join(lines))


def wide_page(numbers: int) -> tuple[bytes, list[Row]]:
    """Seven long lines of small text on the widest page."""
    rows = [Row("TEST-" + "abcdefg"[at], ["10"] * numbers) for at in range(7)]
    lines = (
        text(20, 800 - 4 * at, " ".join([row.label, *row.numbers]), size=2.5)
        for at, row in enumerate(rows)
    )
    return pdf(b"".join(lines), "/MediaBox [0 0 14400 842]"), rows
