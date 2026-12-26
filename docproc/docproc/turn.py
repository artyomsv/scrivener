"""Finds how far a page must be turned clockwise to be upright (part 05, section 6.1). Pure functions."""

from collections import Counter
from collections.abc import Iterable

from docproc.places import Sheet, quarter
from docproc.text_layer import MIN_CHARACTERS, Character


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
