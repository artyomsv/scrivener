"""T-DOC-18: the colours of a picture are the right ones, or the check says "not sure".

No person chose the cases. Each way to pack a picture is combined with each number of bits, each kind
of colour and each way to change it. The test calculates the right picture and compares it with the
one of PDFium.
"""

import functools
import itertools
import zlib
from collections.abc import Callable, Iterator
from typing import NamedTuple

import pytest
from PIL import Image, ImageChops, ImageStat
from pypdfium2 import PdfDocument

from tests.pdfs import pdf, stream
from tests.samples import MEASURED
from tests.test_load_sheet import as_mask, lzw, run_length
from tests.test_lost_parts import SIDE, is_shown
from tests.test_page_image import SCAN, saved

# The mean difference of a pixel, from 0 to 255. Less is only another tone of grey.
TONE = 10
# A black and a white half above, and 16 tones of grey below.
ROWS = [
    bytes(255 * (x >= SIDE // 2) if y < SIDE // 4 else x * 16 // SIDE * 17 for x in range(SIDE))
    for y in range(SIDE)
]
GREY = b"".join(ROWS)
TURNING = "/FunctionType 2 /Domain [0 1] /C0 [1] /C1 [0] /N 1"
WHITE = "/WhitePoint [0.95 1 1.09]"
RED_GREEN_BLUE = "/Gamma [2.2 2.2 2.2] /Matrix [0.41 0.21 0.02 0.36 0.72 0.12 0.18 0.07 0.95]"
OBJECTS = {
    20: stream(b"", "/N 1"),
    21: stream(b"", "/N 3"),
    22: stream(b"{ pop pop 1 exch sub }", "/FunctionType 4 /Domain [0 1 0 1 0 1] /Range [0 1]"),
}


class Space(NamedTuple):
    name: str
    colours: int
    is_turned: bool


def spaces(bits: int) -> Iterator[Space]:
    """Each kind of colour. "is_turned": a high number is dark."""
    most = (1 << min(bits, 8)) - 1
    yield Space("/DeviceGray", 1, False)
    yield Space("[/DeviceGray]", 1, False)
    yield Space(f"[/CalGray << {WHITE} /Gamma 2.2 >>]", 1, False)
    yield Space("[/ICCBased 20 0 R]", 1, False)
    yield Space(f"[/Separation /TEST /DeviceGray << {TURNING} >>]", 1, True)
    yield Space(f"[/DeviceN [/TEST] /DeviceGray << {TURNING} >>]", 1, True)
    if bits <= 8:
        table = bytes(255 - at * 255 // most for at in range(most + 1)).hex()
        yield Space(f"[/Indexed /DeviceGray {most} <{table}>]", 1, True)
    yield Space("/DeviceRGB", 3, False)
    yield Space(f"[/CalRGB << {WHITE} {RED_GREEN_BLUE} >>]", 3, False)
    yield Space("[/ICCBased 21 0 R]", 3, False)
    yield Space("[/DeviceN [/TESTA /TESTB /TESTC] /DeviceGray 22 0 R]", 3, True)


@functools.cache
def plain(bits: int, colours: int, *, before: bool = False) -> bytes:
    """The pixels. "before": each is the difference to the one before it, as in a TIFF."""
    found = bytearray()
    for row in ROWS:
        numbers = [one * 257 >> (16 - bits) for one in row for _ in range(colours)]
        if before:
            old = [0] * colours + numbers
            numbers = [(a - b) % (1 << bits) for a, b in zip(numbers, old, strict=False)]
        line = functools.reduce(lambda whole, one: whole << bits | one, numbers, 0)
        size = -(-len(numbers) * bits // 8)
        found += (line << (size * 8 - len(numbers) * bits)).to_bytes(size)
    return bytes(found)


def _jpeg_2000(bits: int, colours: int) -> bytes:
    if bits == 16:
        low_first = b"".join(one.to_bytes(1) * 2 for one in GREY)
        return saved(Image.frombytes("I;16", (SIDE, SIDE), low_first), "JPEG2000")
    grey = Image.frombytes("L", (SIDE, SIDE), GREY)
    return saved(grey if colours == 1 else Image.merge("RGB", [grey] * 3), "JPEG2000")


def _jpeg(_: int, colours: int) -> bytes:
    grey = Image.frombytes("L", (SIDE, SIDE), GREY)
    whole = grey if colours == 1 else Image.merge("RGB", [grey] * 3)
    return saved(whole, "JPEG", quality=95)


PACKED: dict[str, tuple[Callable[[int, int], bytes], tuple[int, ...]]] = {
    "FlateDecode": (lambda *kind: zlib.compress(plain(*kind)), (1, 2, 4, 8, 16)),
    "LZWDecode": (lambda *kind: lzw(plain(*kind)), (1, 8)),
    "RunLengthDecode": (lambda *kind: run_length(plain(*kind)), (1, 8)),
    "DCTDecode": (_jpeg, (8,)),
    "JPXDecode": (_jpeg_2000, (8, 16)),
}


def _right(bits: int, *, is_turned: bool, is_hidden: bool) -> bytes:
    """What a person should see, with the number of greys that the picture has."""
    most = (1 << min(bits, 8)) - 1
    found = []
    for one in range(256):
        step = one * 257 >> (16 - min(bits, 8))
        grey = step * 255 // most
        found.append(255 if is_hidden and step <= most // 3 else 255 - grey if is_turned else grey)
    return GREY.translate(bytes(found))


def _seen(content: bytes) -> Image.Image:
    """The place of the picture. It is 400 points wide."""
    page: Image.Image = PdfDocument(content)[0].render(scale=0.5).to_pil().convert("L")
    return page.crop((27, 198, 223, 394))


@functools.cache
def _good(pixels: bytes) -> Image.Image:
    return _seen(alone(stream(zlib.compress(pixels), _words("FlateDecode", "/DeviceGray", "8"))))


def _words(name: str, space: str, bits: str, more: str = "") -> str:
    size = f"/Width {SIDE} /Height {SIDE} /Filter /{name}"
    said = f"/BitsPerComponent {bits}" if bits else ""
    return f"/Type /XObject /Subtype /Image {size} /ColorSpace {space} {said} {more}"


def alone(one: bytes) -> bytes:
    return pdf(SCAN, "", {10: one, **OBJECTS}, (10,))


def _difference(content: bytes, right: bytes) -> float:
    return ImageStat.Stat(ImageChops.difference(_seen(content), _good(right))).mean[0]


@functools.cache
def _packed(name: str, bits: int, colours: int) -> bytes:
    return PACKED[name][0](bits, colours)


def _pages(name: str, bits: int, said: str) -> Iterator[tuple[str, bytes, bytes]]:
    """Each page with its name and the pixels that it should show."""
    most = (1 << bits) - 1
    for space, way in itertools.product(spaces(bits), ("", "turned", "same", "hidden")):
        if name == "JPXDecode" and bits == 16 and space.colours > 1:
            continue
        top = most if "/Indexed" in space.name else 1
        limits = {"turned": f"/Decode [{f'{top} 0 ' * space.colours}]"}
        limits["same"] = f"/Decode [{f'0 {top} ' * space.colours}]"
        limits["hidden"] = f"/Mask [{f'0 {most // 3} ' * space.colours}]"
        words = _words(name, space.name, said, limits.get(way, ""))
        content = alone(stream(_packed(name, bits, space.colours), words))
        turned = space.is_turned != (way == "turned")
        right = _right(bits, is_turned=turned, is_hidden=way == "hidden")
        yield f"{space.name} {way}", content, right
        if space.name == "/DeviceGray" and way in ("", "turned"):
            mask = as_mask(stream(_packed(name, bits, 1), words), "SMask")
            yield f"soft mask {way}", mask, _right(bits, is_turned=not turned, is_hidden=False)


# A JPEG 2000 says itself how many bits it has, so the PDF can leave it out or say something else.
CASES = [
    (name, bits, str(bits) if said is None else said)
    for name, (_, every) in PACKED.items()
    for bits in every
    for said in (("", "4", "8", "16") if name == "JPXDecode" else (None,))
]


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(("name", "bits", "said"), CASES)
def test_the_colours_of_a_picture_are_right_or_nobody_sees_it(
    name: str, bits: int, said: str
) -> None:
    missed, shown, count = [], 0, 0
    for what, content, right in _pages(name, bits, said):
        count += 1
        if not is_shown(content):
            continue
        shown += 1
        difference = _difference(content, right)
        if difference > TONE:
            missed.append(f"{what}: {difference:.0f}")
    MEASURED.append(f"{name} {bits} bits, says {said or 'nothing'}: {shown} of {count} shown")
    assert not missed
    # Without this, a check that refuses everything would be green.
    if name == "JPXDecode":
        assert shown
    else:  # Three colours with 1 or 2 bits and a hidden one are refused (load_sheet).
        assert shown == count - (4 if bits < 4 else 0)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("name", ["FlateDecode", "LZWDecode"])
@pytest.mark.parametrize("bits", [1, 2, 4, 8, 16])
@pytest.mark.parametrize("colours", [1, 3])
def test_a_predictor_gives_the_right_pixels_or_nobody_sees_it(
    name: str, bits: int, colours: int
) -> None:
    """PDFium reads the one of TIFF in a wrong way when a pixel has 2 or 4 bits."""
    pack = zlib.compress if name == "FlateDecode" else lzw
    right = _right(bits, is_turned=False, is_hidden=False)
    pixels = plain(bits, colours)
    row = len(pixels) // SIDE
    as_png = b"".join(b"\0" + pixels[at : at + row] for at in range(0, len(pixels), row))
    for number, data in ((2, plain(bits, colours, before=True)), (15, as_png)):
        packing = f"/Predictor {number} /Colors {colours} /Columns {SIDE} /BitsPerComponent {bits}"
        space = "/DeviceGray" if colours == 1 else "/DeviceRGB"
        words = _words(name, space, str(bits), f"/DecodeParms << {packing} >>")
        content = alone(stream(pack(data), words))
        is_right = _difference(content, right) <= TONE
        assert is_right == (number == 15 or bits not in (2, 4))
        assert is_shown(content) == is_right


@pytest.mark.covers("FR-22")
def test_the_calculated_picture_is_no_empty_one() -> None:
    """The control: another picture is far away from the right one."""
    turned = _right(8, is_turned=True, is_hidden=False)
    content = alone(stream(zlib.compress(GREY), _words("FlateDecode", "/DeviceGray", "8")))
    assert _difference(content, GREY) == 0
    assert _difference(content, turned) > 5 * TONE
