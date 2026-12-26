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
