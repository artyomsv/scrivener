"""Places on an upright page (part 05, section 6.4). Pure functions: nothing here reads a file."""

import math
from dataclasses import dataclass

# x0, y0, x1, y1. In a PDF y goes up, in points. In a page set y goes down, from 0 to 1.
type Box = tuple[float, float, float, float]

# How far a letter goes above and below its line, in sizes of the text. The font also has such numbers,
# but a bad one makes one line as high as three, and the letters of one line differ.
ABOVE, BELOW = 0.95, 0.25
FOOT = BELOW / (ABOVE + BELOW)  # the part of a box that is below the line

# Degrees. With more, the end of a wide line with small text is as high as the next line.
MAX_SLANT = 0.1

_DECIMALS = 4


@dataclass(frozen=True)
class Sheet:
    """The visible box of a PDF page in points, and how far it is turned clockwise to be upright."""

    left: float
    bottom: float
    right: float
    top: float
    turned: int = 0

    def __post_init__(self) -> None:
        # The comparison is also false for a value that is no number.
        if not (0 < self.width < math.inf and 0 < self.height < math.inf):
            raise ValueError("A page has a width and a height")
        if self.turned not in (0, 90, 180, 270):
            raise ValueError("A page is turned by 0, 90, 180 or 270 degrees")

    @property
    def width(self) -> float:
        return self.right - self.left

    @property
    def height(self) -> float:
        return self.top - self.bottom

    def place(self, box: Box) -> Box:
        """The place on the upright page. What is outside of the page is cut off."""
        if not all(map(math.isfinite, box)):
            raise ValueError("A place has four numbers")
        first, second = self._turn(box[0], box[1]), self._turn(box[2], box[3])
        (x0, x1), (y0, y1) = (sorted(pair) for pair in zip(first, second, strict=True))
        return _part(x0), _part(y0), _part(x1), _part(y1)

    def _turn(self, x: float, y: float) -> tuple[float, float]:
        across, down = (x - self.left) / self.width, (self.top - y) / self.height
        match self.turned:
            case 90:
                return 1 - down, across
            case 180:
                return 1 - across, 1 - down
            case 270:
                return down, 1 - across
            case _:
                return across, down


def turned_place(place: Box, turn: int) -> Box:
    """A place from 0 to 1, after the page is turned clockwise by 0, 90, 180 or 270 degrees."""
    for _ in range(turn // 90):
        x0, y0, x1, y1 = place
        place = _part(1 - y1), x0, _part(1 - y0), x1
    return place


def around(boxes: list[Box]) -> Box:
    """The smallest box that holds all of them, whatever corner comes first. There must be one."""
    across = [x for box in boxes for x in box[::2]]
    up = [y for box in boxes for y in box[1::2]]
    return min(across), min(up), max(across), max(up)


def quarter(angle: float) -> int | None:
    """The full turn of 0, 90, 180 or 270 degrees that is at this angle, or None."""
    if not math.isfinite(angle):
        return None
    near = round(angle / 90) * 90
    return near % 360 if abs(angle - near) <= MAX_SLANT else None


def _part(value: float) -> float:
    return round(1.0 if value > 1 else value if value > 0 else 0.0, _DECIMALS)
