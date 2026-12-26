"""The frame around a content that hides its exact size (part 02, section 11).

8 bytes with the real size, the content, then zero bytes up to the next step of Padmé.
"""

from docproc.crypto import Writable

_HEAD = 8
_SMALLEST = 256


class WrongFrame(Exception):
    """A frame that "wrap" never makes, or one with another size than expected."""


def frame_size(content_size: int) -> int:
    if content_size < 0:
        raise ValueError("A content has no negative size")
    length = _HEAD + content_size
    if length <= _SMALLEST:
        return _SMALLEST
    exponent = length.bit_length() - 1
    mask = (1 << (exponent - exponent.bit_length())) - 1
    return (length + mask) & ~mask


def wrap(content: bytes) -> bytes:
    framed = len(content).to_bytes(_HEAD, "big") + content
    return framed.ljust(frame_size(len(content)), b"\0")


class Unwrapped:
    """Takes a frame in pieces and gives only the content to the target."""

    def __init__(self, target: Writable, content_size: int) -> None:
        self._target = target
        self._size = content_size
        self._head = b""
        self._seen = 0

    def write(self, piece: bytes, /) -> None:
        rest = self._after_head(piece)
        missing = max(0, self._size - self._seen)
        self._target.write(rest[:missing])
        if rest[missing:].strip(b"\0"):
            raise WrongFrame
        self._seen += len(rest)

    def _after_head(self, piece: bytes) -> bytes:
        missing = _HEAD - len(self._head)
        if missing == 0:
            return piece
        self._head += piece[:missing]
        if len(self._head) == _HEAD and int.from_bytes(self._head, "big") != self._size:
            raise WrongFrame
        return piece[missing:]

    def finish(self) -> None:
        """The content is whole only when this returns."""
        if len(self._head) + self._seen != frame_size(self._size):
            raise WrongFrame
