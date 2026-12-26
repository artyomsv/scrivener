"""T-CRY-09: only the steps of part 02, section 11 appear, and the content comes back whole."""

import pytest

from docproc import padding
from tests.samples import Bytes, content, unwrap


@pytest.mark.parametrize(
    ("size", "framed"),
    [(2, 256), (2_492, 2_560), (50_000_000, 50_331_648), (248, 256), (249, 272), (2_553, 2_688)],
)
@pytest.mark.covers("NFR-01")
def test_the_sizes_of_the_specification(size: int, framed: int) -> None:
    assert padding.frame_size(size) == framed


@pytest.mark.parametrize("size", [0, 1, 247, 248, 249, 2_552, 2_553, 1_048_576])
def test_the_content_comes_back(size: int) -> None:
    frame = padding.wrap(content(size))

    assert len(frame) == padding.frame_size(size)
    assert unwrap(frame, size) == content(size)


def test_the_pieces_can_have_any_size() -> None:
    frame, target = padding.wrap(content(300)), Bytes()
    unwrapped = padding.Unwrapped(target, 300)
    for number in range(len(frame)):
        unwrapped.write(frame[number : number + 1])
    unwrapped.finish()

    assert bytes(target.data) == content(300)


@pytest.mark.parametrize("size", [0, 99, 101, 248, 249, 2**63])
def test_another_size_than_the_expected_one_is_refused(size: int) -> None:
    with pytest.raises(padding.WrongFrame):
        unwrap(padding.wrap(content(100)), size)


@pytest.mark.parametrize("place", [108, 109, 255])
def test_a_byte_in_the_padding_is_refused(place: int) -> None:
    frame = bytearray(padding.wrap(content(100)))
    frame[place] = 1

    with pytest.raises(padding.WrongFrame):
        unwrap(bytes(frame), 100)


@pytest.mark.parametrize("length", [0, 7, 8, 107, 108, 255, 257, 272])
def test_a_frame_with_another_length_is_refused(length: int) -> None:
    frame = padding.wrap(content(100)).ljust(300, b"\0")[:length]

    with pytest.raises(padding.WrongFrame):
        unwrap(frame, 100)


def test_a_negative_size_has_no_frame() -> None:
    with pytest.raises(ValueError, match="negative"):
        padding.frame_size(-1)
