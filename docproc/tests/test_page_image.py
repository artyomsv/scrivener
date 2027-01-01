"""T-DOC-18: the picture of each page has the right size, turn and form, and holds only pixels."""

import base64
import io
import json
import zlib
from contextlib import closing
from dataclasses import replace
from pathlib import Path
from random import Random
from typing import Any

import pytest
from PIL import Image, ImageCms, PngImagePlugin, UnidentifiedImageError

from docproc import image_worker, page_image
from docproc.file_type import JPEG, MAX_IMAGE_BYTES, PNG, has_only_pixels
from docproc.job import JobFailed
from docproc.ocr import PageImage
from docproc.packet import Limits
from docproc.page_image import make_page_image
from docproc.scan import MAX_MEMORY, START_TIME
from docproc.worker_process import Worker
from tests.pdfs import pdf, stream
from tests.samples import MEASURED, ROOT
from tests.test_scan import endless, three_pages

BLACK_CORNER = b"0 742 100 100 re f"  # above on the left
CORNERS = {0: "above left", 90: "above right", 180: "below right", 270: "below left"}
LIMITS = Limits(
    **dict.fromkeys(Limits.__dataclass_fields__, 1)
    | {"page_timeout_seconds": 60, "max_page_pixels": 100_000_000, "image_side": 2_000}
)


@pytest.fixture
def path(tmp_path: Path) -> Path:
    return tmp_path / "1"


def made(path: Path, content: bytes, page: int = 1, turned: int | None = None) -> PageImage:
    path.write_bytes(content)
    image = make_page_image(path, page, turned, LIMITS)
    assert image is not None
    kind = JPEG if image.type == JPEG else PNG
    data = image.file.read_bytes()
    assert has_only_pixels(io.BytesIO(data), kind)
    assert len(data) <= MAX_IMAGE_BYTES
    assert max(image.width, image.height) <= 2_000
    return image


def opened(image: PageImage) -> Image.Image:
    with Image.open(image.file) as picture:
        assert picture.size == (image.width, image.height)
        assert (
            picture.info.keys() - {"jfif", "jfif_version", "jfif_unit", "jfif_density"}
        ) == set()
        return picture.convert("L")


def corner(picture: Image.Image) -> str:
    """Where the dark corner is."""
    width, height = picture.size
    return " ".join(
        f"{row} {side}"
        for row, y in (("above", height // 20), ("below", height - height // 20))
        for side, x in (("left", width // 20), ("right", width - width // 20))
        if bytes(picture.crop((x, y, x + 1, y + 1)).tobytes())[0] < 100
    )


def photo(size: tuple[int, int] = (400, 300), **more: Any) -> bytes:
    """White, with a dark corner above on the left."""
    picture = Image.new("RGB", size, "white")
    picture.paste("black", (0, 0, size[0] // 5, size[1] // 5))
    return saved(picture, "JPEG", **more)


def saved(picture: Image.Image, kind: str, **more: Any) -> bytes:
    file = io.BytesIO()
    picture.save(file, kind, **more)
    return file.getvalue()


# --- Pages of a PDF


@pytest.mark.covers("FR-22")
def test_a_page_of_a_letter(path: Path) -> None:
    letter = (ROOT / "testdata" / "made" / "TEST-letter.pdf").read_bytes()
    image = made(path, letter, 2)

    assert (image.type, image.turned, image.height) == (PNG, 0, 2_000)
    assert image.file == path.with_name("image-2")


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("own", [0, 90, 180, 270])
@pytest.mark.parametrize("turned", [None, 0, 90, 180, 270])
def test_a_page_is_turned_from_what_the_file_holds(
    path: Path, own: int, turned: int | None
) -> None:
    """ "turned" counts without the /Rotate of the file. Without a number the file decides."""
    image = made(path, pdf(BLACK_CORNER, f"/Rotate {own}"), 1, turned)

    right = own if turned is None else turned
    assert image.turned == right
    assert corner(opened(image)) == CORNERS[right]
    assert (image.width < image.height) == (right in (0, 180))


def test_a_small_page_is_not_blown_up(path: Path) -> None:
    image = made(path, pdf(b"", "/MediaBox [0 0 72 144]"))

    assert (image.width, image.height) == (300, 600)


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("form", ["/AcroForm << /Fields [10 0 R] >>", ""])
@pytest.mark.parametrize(
    "kind", ["Widget /FT /Tx /T (TEST)", "Widget /FT /Tx", "FreeText", "Stamp"]
)
def test_fields_and_notes_are_in_the_picture(path: Path, kind: str, form: str) -> None:
    """Also a field that the form does not name, or that has no name."""
    box = b"<< /Type /XObject /Subtype /Form /BBox [0 0 100 100] /Length 18 >>\nstream\n0 0 100 100 re f  \nendstream"
    note = f"<< /Type /Annot /Subtype /{kind} /F 4 /Rect [0 742 100 842] /AP << /N 11 0 R >> >>"
    fields = f"<< /Type /Catalog /Pages 2 0 R {form} >>".encode()
    content = pdf(b"", "/Annots [10 0 R]", {1: fields, 10: note.encode(), 11: box})

    assert corner(opened(made(path, content))) == "above left"


@pytest.mark.covers("NFR-24")
def test_a_page_that_nobody_can_draw_has_no_picture(path: Path) -> None:
    path.write_bytes(three_pages(b"/X10 Do", endless()))
    limits = Limits(**{**vars(LIMITS), "page_timeout_seconds": 3})

    assert make_page_image(path, 2, None, limits) is None
    assert make_page_image(path, 9, None, limits) is None
    assert make_page_image(path, 3, None, limits)


SCAN = b"500 0 0 700 20 20 cm /X10 Do"


def scan(filter_name: str, data: bytes, side: int = 400) -> bytes:
    """The object of a grey picture that fills the page of a scan."""
    return stream(
        data,
        f"/Type /XObject /Subtype /Image /Width {side} /Height {side} /ColorSpace /DeviceGray"
        f" /BitsPerComponent {1 if filter_name == 'JBIG2Decode' else 8} /Filter /{filter_name}",
    )


BLACK = Image.new("L", (400, 400))
SCANS = {
    "DCTDecode": saved(BLACK, "JPEG"),
    "FlateDecode": zlib.compress(BLACK.tobytes()),
    "JPXDecode": saved(BLACK, "JPEG2000"),
    "RunLengthDecode": b"\x81\0" * 1_250 + b"\x80",
}


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("name", SCANS)
def test_a_scan_is_in_the_picture(path: Path, name: str) -> None:
    image = made(path, pdf(SCAN, "", {10: scan(name, SCANS[name])}, (10,)))

    assert opened(image).getpixel((image.width // 2, image.height // 2)) == 0


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("name", "data"),
    [
        *((name, b"") for name in SCANS),
        ("DCTDecode", SCANS["DCTDecode"][:30]),
        ("JPXDecode", SCANS["JPXDecode"][:-20]),
        ("RunLengthDecode", SCANS["RunLengthDecode"][:1_000]),
        ("JBIG2Decode", b"TEST" * 50),
        ("TEST", b"TEST"),
    ],
)
def test_a_scan_that_cannot_be_read_is_never_a_white_page(
    path: Path, name: str, data: bytes
) -> None:
    """PDFium leaves such a picture out without a fault."""
    path.write_bytes(pdf(SCAN, "", {10: scan(name, data)}, (10,)))

    assert make_page_image(path, 1, None, LIMITS) is None


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("good", [True, False])
@pytest.mark.parametrize("place", ["form", "form in a form", "note"])
def test_a_lost_picture_is_found_at_each_place(path: Path, place: str, good: bool) -> None:
    def form(inner: int) -> bytes:
        words = f"/Type /XObject /Subtype /Form /BBox [0 0 595 842] /Resources << /XObject << /X10 {inner} 0 R >> >>"
        return stream(SCAN if inner == 10 else b"/X10 Do", words)

    objects = {10: scan("DCTDecode", SCANS["DCTDecode"] if good else b"TEST"), 11: form(10)}
    objects[12] = form(11)
    objects[13] = b"<< /Type /Annot /Subtype /Stamp /F 4 /Rect [0 0 595 842] /AP << /N 11 0 R >> >>"
    draw = {"form": b"/X11 Do", "form in a form": b"/X12 Do", "note": b""}[place]
    path.write_bytes(pdf(draw, "/Annots [13 0 R]" if place == "note" else "", objects, (11, 12)))

    assert (make_page_image(path, 1, None, LIMITS) is not None) == good


@pytest.mark.covers("NFR-24")
def test_a_huge_picture_in_a_small_pdf_costs_only_its_page(path: Path) -> None:
    """L47 does not see it: the page is small. L82 is below the wall, the memory of the worker."""

    def page(side: int) -> bytes:
        packer = zlib.compressobj(1)
        rows = b"".join(packer.compress(bytes(side)) for _ in range(side)) + packer.flush()
        return pdf(SCAN, "", {10: scan("FlateDecode", rows, side)}, (10,))

    assert made(path, page(17_000))
    # Its pixels need 289 MB. The same file with less memory: so there is this wall behind the limit.
    assert answer_with(path, MAX_MEMORY // 8) == b'{"fault": "file_damaged"}'

    path.write_bytes(page(17_321))
    assert answer_with(path, MAX_MEMORY) == b'{"fault": "file_damaged"}'
    assert make_page_image(path, 1, None, LIMITS) is None


def answer_with(path: Path, memory: int) -> bytes | None:
    words = path, 1, -1, LIMITS.max_page_pixels, LIMITS.image_side, memory
    with closing(Worker("docproc.image_worker", *words, max_bytes=page_image.MAX_ANSWER)) as worker:
        worker.wait_until_ready(START_TIME)
        return worker.line(60)


@pytest.mark.covers("NFR-24")
def test_a_page_with_too_many_pixels_is_not_drawn(path: Path) -> None:
    path.write_bytes(pdf(b"", "/MediaBox [0 0 72 72]"))  # 300 x 300 pixels

    assert make_page_image(path, 1, None, replace(LIMITS, max_page_pixels=90_001))
    with pytest.raises(JobFailed) as failed:
        make_page_image(path, 1, None, replace(LIMITS, max_page_pixels=89_000))
    assert failed.value.code == "page_too_large"


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize("box", ["0 0 0 842", "0 0 595 0", "0 0 0 0"])
def test_a_page_with_a_side_of_zero_is_not_shown(path: Path, box: str) -> None:
    """PDFium takes the size of a letter for it, and can cut the paper."""
    path.write_bytes(pdf(b"", f"/MediaBox [{box}]"))

    assert make_page_image(path, 1, None, LIMITS) is None


# --- Photos and other pictures


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(
    ("orientation", "turned", "place"),
    [
        (1, 0, "above left"),
        (2, 0, "above right"),
        (3, 180, "below right"),
        (4, 180, "below left"),
        (5, 270, "above left"),
        (6, 90, "above right"),
        (7, 90, "below right"),
        (8, 270, "below left"),
    ],
)
def test_the_camera_says_how_it_was_held(
    path: Path, orientation: int, turned: int, place: str
) -> None:
    exif = Image.Exif()
    exif[0x0112] = orientation
    image = made(path, photo(exif=exif))

    assert (image.turned, corner(opened(image))) == (turned, place)
    # When the text of the page says another turn, it wins over the camera.
    assert made(path, photo(exif=exif), 1, 90).turned == 90


@pytest.mark.covers("NFR-21")
def test_a_photo_with_camera_data_gives_a_picture_without_it(path: Path) -> None:
    exif = Image.Exif()
    exif[0x010F] = "CANARY-camera"
    exif.get_ifd(0x8825)[29] = "CANARY-place"
    profile = ImageCms.ImageCmsProfile(ImageCms.createProfile("sRGB")).tobytes()
    more: dict[str, Any] = {"exif": exif, "comment": b"CANARY-comment", "icc_profile": profile}
    jpeg = photo(**more)
    words = PngImagePlugin.PngInfo()
    words.add_text("Author", "CANARY-author")
    png = saved(Image.open(io.BytesIO(jpeg)), "PNG", pnginfo=words, icc_profile=profile, exif=exif)

    for content in (jpeg, png):
        assert content.count(b"CANARY-") >= 2
        assert b"CANARY-" not in made(path, content + b"CANARY-behind the end").file.read_bytes()


@pytest.mark.parametrize(
    ("picture", "dark"),
    [
        (Image.new("RGBA", (9, 9), (0, 0, 0, 0)), False),
        (Image.new("RGBA", (9, 9), (0, 0, 0, 255)), True),
        (Image.new("LA", (9, 9), (0, 0)), False),
        (Image.new("1", (9, 9), 1), False),
        (Image.new("P", (9, 9), 0), True),
        (Image.new("I;16", (9, 9), 0x2000), True),
        (Image.new("I;16", (9, 9), 0xF000), False),
    ],
)
def test_each_kind_of_png_stands_on_white(path: Path, picture: Image.Image, dark: bool) -> None:
    image = made(path, saved(picture, "PNG"))

    assert (image.width, image.height) == (9, 9)
    assert (opened(image).tobytes()[0] < 100) == dark


@pytest.mark.parametrize("mode", ["L", "RGB", "CMYK"])
def test_a_large_photo_becomes_smaller(path: Path, mode: str) -> None:
    image = made(path, saved(Image.new(mode, (6_000, 3_000)), "JPEG"))

    assert (image.width, image.height) == (2_000, 1_000)


def test_a_picture_with_very_much_in_it_stays_below_2_mb(path: Path) -> None:
    noise = Image.frombytes("RGB", (2_000, 2_000), Random(1).randbytes(12_000_000))
    image = made(path, saved(noise, "PNG"))

    MEASURED.append(f"picture of noise: {image.width} px, {image.file.stat().st_size} bytes")
    assert image.type == JPEG
    assert 1_000 < image.width < 2_000


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize("side", [10_001, 65_535])
def test_too_many_pixels_are_refused_before_they_are_unpacked(path: Path, side: int) -> None:
    head = side.to_bytes(4, "big") + (10_000).to_bytes(4, "big") + b"\x08\0\0\0\0"
    size = b"IHDR" + head
    path.write_bytes(
        b"\x89PNG\r\n\x1a\n\0\0\0\x0d"
        + size
        + zlib.crc32(size).to_bytes(4, "big")
        + b"\0\0\0\0IDAT"
    )
    with pytest.raises(JobFailed) as failed:
        make_page_image(path, 1, None, LIMITS)
    assert failed.value.code == "page_too_large"


def test_the_largest_picture_fits_into_the_memory(path: Path) -> None:
    image = made(path, saved(Image.new("RGBA", (10_000, 10_000), "white"), "PNG"))

    assert (image.width, image.height) == (2_000, 2_000)


@pytest.mark.parametrize("content", [photo()[:-400], b"TEST", photo()[:40]])
def test_a_damaged_picture_costs_only_its_page(path: Path, content: bytes) -> None:
    path.write_bytes(content)

    assert make_page_image(path, 1, None, LIMITS) is None


OTHER_FORMS = ["BMP", "GIF", "ICO", "PPM", "TGA", "TIFF", "WEBP"]


def opens(path: Path, kind: str) -> bool:
    try:
        image_worker._opened(str(path), kind, None, 100_000_000, 2_000)
    except UnidentifiedImageError:
        return False
    return True


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize("form", OTHER_FORMS)
def test_pillow_opens_only_jpeg_and_png(
    path: Path, form: str, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The test goes around the look at the first bytes, so only the list of Pillow is left."""
    path.write_bytes(saved(Image.new("RGB", (9, 9)), form))
    assert make_page_image(path, 1, None, LIMITS) is None
    assert (opens(path, JPEG), opens(path, PNG)) == (False, False)

    # Planted fault: without the list, Pillow opens this file.
    real = Image.open
    monkeypatch.setattr(Image, "open", lambda file, formats: real(file))
    assert opens(path, JPEG)


def test_the_list_of_pillow_has_two_forms(path: Path) -> None:
    assert image_worker._FORMATS == {JPEG: "JPEG", PNG: "PNG"}
    for content, kind, other in ((GOOD_JPEG, JPEG, PNG), (GOOD_PNG, PNG, JPEG)):
        path.write_bytes(content)
        assert (opens(path, kind), opens(path, other)) == (True, False)


@pytest.mark.covers("FR-22")
def test_a_photo_with_a_second_picture_shows_the_first(path: Path) -> None:
    """Some cameras put a second picture into one JPEG file."""
    second = Image.new("RGB", (400, 300), "black")
    first = Image.open(io.BytesIO(photo()))
    content = saved(first, "MPO", save_all=True, append_images=[second])

    assert corner(opened(made(path, content))) == "above left"


# --- Answers that nobody trusts

GOOD_PNG = saved(Image.new("L", (3, 2)), "PNG")
GOOD_JPEG = saved(Image.new("L", (3, 2)), "JPEG")


def answer(picture: bytes = GOOD_PNG, **changes: Any) -> bytes:
    text = base64.b64encode(picture).decode()
    good = {"type": PNG, "width": 3, "height": 2, "turned": 90, "unsure": False, "content": text}
    return json.dumps(good | changes).encode()


@pytest.mark.parametrize(
    "line",
    [
        b"TEST",
        b"[]",
        b'{"fault": "TEST"}',
        answer(more=1),
        answer(turned=0),
        answer(turned=90.0),
        answer(unsure=None),
        answer(unsure=1),
        answer().replace(b'"unsure": false, ', b""),
        answer(type=JPEG),
        answer(type="text/html"),
        answer(width=4),
        answer(width=3.0),
        answer(width=2_001),
        answer(content="TEST*"),
        answer(content=None),
        answer(b"<script>"),
        answer(GOOD_PNG + b"CANARY"),
        answer(GOOD_PNG[:33] + b"\0\0\0\4tEXtTEST\0\0\0\0" + GOOD_PNG[33:]),
        answer(GOOD_JPEG + b"CANARY", type=JPEG),
        answer(GOOD_JPEG[:2] + b"\xff\xfe\0\6TEST" + GOOD_JPEG[2:], type=JPEG),
        answer(GOOD_JPEG[:-2] + b"\xff\xfe\0\6TEST\xff\xd9", type=JPEG),
    ],
)
def test_nobody_trusts_the_worker_of_the_pictures(line: bytes, path: Path) -> None:
    with pytest.raises(JobFailed) as failed:
        page_image._checked(line, 90, 2_000, path)
    assert failed.value.code == "internal_error"
    assert not path.exists()


@pytest.mark.parametrize("unsure", [True, False])
def test_the_mark_of_the_worker_is_taken(path: Path, unsure: bool) -> None:
    image = page_image._checked(answer(unsure=unsure), 90, 2_000, path)

    assert image is not None
    assert image.unsure is unsure


def test_a_good_answer_is_taken(path: Path) -> None:
    assert page_image._checked(answer(), 90, 2_000, path)
    assert page_image._checked(answer(GOOD_JPEG, type=JPEG), None, 2_000, path)
    assert page_image._checked(b'{"fault": "file_damaged"}', None, 2_000, path) is None


def test_the_limit_of_bytes_is_checked_again(path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(page_image, "MAX_IMAGE_BYTES", len(GOOD_PNG) - 1)
    with pytest.raises(JobFailed):
        page_image._checked(answer(), 90, 2_000, path)


def test_a_picture_worker_that_does_not_start_is_our_fault(
    path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(page_image, "MAX_MEMORY", "TEST")
    path.write_bytes(photo())
    with pytest.raises(JobFailed) as failed:
        make_page_image(path, 1, None, LIMITS)
    assert failed.value.code == "internal_error"
