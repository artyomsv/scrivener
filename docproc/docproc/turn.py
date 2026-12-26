"""Finds how far a page must be turned clockwise to be upright (part 05, section 6.1). Pure functions."""

import math
from collections import Counter
from collections.abc import Iterable

from docproc.places import Sheet
from docproc.text_layer import MIN_CHARACTERS, Character

# A scanned page is never quite straight. More than this is text on purpose, like a mark across the page.
MAX_SLANT = 10


def quarter(angle: float) -> int | None:
    """The full turn of 0, 90, 180 or 270 degrees that is near this angle, or None."""
    if not math.isfinite(angle):
        return None
    near = round(angle / 90) * 90
    return near % 360 if abs(angle - near) <= MAX_SLANT else None


def turn_of(characters: Iterable[Character], sheet: Sheet) -> int:
    """The direction of the most visible characters. With too few of them, the turn of the file.

    The turn of the file ("sheet.turned") also wins when two directions have the same number.
    """
    counts = Counter(
        turned
        for one in characters
        if not one.is_space
        and (turned := quarter(one.angle)) is not None
        and not one.is_hidden(sheet)
    )
    if counts.total() < MIN_CHARACTERS:
        return sheet.turned
    return max(sorted(counts), key=lambda turned: (counts[turned], turned == sheet.turned))
