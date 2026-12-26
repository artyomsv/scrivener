"""T-DOC-17: a page with far too much on it ends before the time of L46, or its process is killed."""

import json
import subprocess
import sys
import time
import unicodedata
from pathlib import Path
from typing import Any

import pytest

from docproc.page_text import MAX_CHARACTERS
from docproc.pdf_page import MAX_NOTES, MAX_PARTS
from tests.number_pages import heap_page, wide_page
from tests.pdfs import OWN, form, letters, pdf, text
from tests.samples import MEASURED

PAGE_TIME = 120  # L46
MAX_MEGABYTES = 1024
MARKS = "\u0301\u0323"  # one above the letter, one below it


def read(folder: Path, name: str, data: bytes) -> dict[str, Any]:
    path = folder / "TEST-page.pdf"
    path.write_bytes(data)
    done = subprocess.run(
        [sys.executable, "-m", "tests.read_page", str(path)],
        cwd=Path(__file__).parents[1],
        timeout=PAGE_TIME,
        check=True,
        capture_output=True,
        text=True,
    )
    found: dict[str, Any] = json.loads(done.stdout)
    MEASURED.append(f"{name}, {len(data)} bytes: {found}")
    assert found["megabytes"] < MAX_MEGABYTES
    return found


# A PDF reader leaves out what stands on one place, so these pages are large.
LARGE = "/MediaBox [0 0 6000 15000]"


def lines(count: int, words: str) -> bytes:
    return b"".join(text(20, 14_900 - 12 * at, words) for at in range(count))


@pytest.mark.covers("NFR-24")
def test_many_characters_are_read(tmp_path: Path) -> None:
    found = read(tmp_path, "many characters", pdf(lines(199, "TEST " * 200), LARGE))

    assert found["choice"] == "TEXT_LAYER"
    assert MAX_CHARACTERS * 0.9 < found["characters"] < MAX_CHARACTERS


def test_many_letters_that_are_texts_of_their_own(tmp_path: Path) -> None:
    lines = b"".join(letters(20, 14_900 - 12 * at, "TEST " * 180) for at in range(199))
    found = read(tmp_path, "many single letters", pdf(lines, LARGE))

    assert found["choice"] == "TEXT_LAYER"
    assert found["words"] == 199 * 180


def test_a_large_table_is_read(tmp_path: Path) -> None:
    rows = b"".join(
        text(20 + 100 * column, 14_900 - 12 * row, "0.01")
        for row in range(900)
        for column in range(40)
    )
    found = read(tmp_path, "a table with 900 rows and 40 columns", pdf(rows, LARGE))

    assert found["choice"] == "TEXT_LAYER"
    assert (found["words"], found["blocks"]) == (36_000, ["TABLE"])


def test_wide_lines_of_numbers_are_read(tmp_path: Path) -> None:
    """The time must not grow with the square of the numbers on a line."""
    data, rows = wide_page(2000)
    found = read(tmp_path, "7 lines with 2,000 numbers", data)

    assert (found["choice"], found["words"]) == ("TEXT_LAYER", 2001 * len(rows))
    assert found["seconds"] < 8


def test_many_numbers_on_one_place_need_ocr(tmp_path: Path) -> None:
    found = read(tmp_path, "48,000 numbers on one place", heap_page(48_000))

    assert found["choice"] == "OCR"
    # Much room for a slow machine: 3 to 10 s, and more than 120 s when each is compared with each.
    assert found["seconds"] < 60


@pytest.mark.parametrize(
    ("name", "data"),
    [
        ("too many characters", pdf(lines(1000, "TEST " * 200), LARGE)),
        ("too many words", pdf(lines(199, "T " * 499), LARGE)),
        ("too many pictures", pdf(b"9 0 0 9 9 9 cm " + b"/X6 Do " * (MAX_PARTS + 1))),
        ("too many lines", pdf(b"0 0 9 9 re f " * (MAX_PARTS + 1))),
        (
            "too many notes",
            pdf(
                lines(9, "TEST " * 20),
                f"{LARGE} /Annots [{f'{OWN} 0 R ' * (MAX_NOTES + 1)}]",
                {OWN: b"<< /Type /Annot /Subtype /Link /Rect [0 0 9 9] >>"},
            ),
        ),
    ],
    ids=lambda value: value if isinstance(value, str) else "",
)
def test_a_page_with_too_much_needs_ocr(tmp_path: Path, name: str, data: bytes) -> None:
    assert read(tmp_path, name, data)["choice"] == "OCR"


def test_a_word_of_letter_marks(tmp_path: Path) -> None:
    """In parts of 20,000: PDFium cuts a longer one."""
    word = b"BT /M 10 Tf 1 Tc 9 700 Td " + (b"(" + b"AB" * 10_000 + b") Tj ") * 9 + b"ET"
    found = read(tmp_path, "a word of marks", pdf(word, "/MediaBox [0 0 2000000 842]"))

    assert found["choice"] == "TEXT_LAYER"
    assert (found["words"], found["characters"]) == (1, 180_000)


def test_nfc_of_many_marks_is_fast() -> None:
    """Python 3.12.13 needs 23 seconds for this, because the time grew with the square."""
    begin = time.monotonic()
    unicodedata.normalize("NFC", "a" + MARKS * (MAX_CHARACTERS // 2))
    seconds = time.monotonic() - begin

    MEASURED.append(f"NFC of {MAX_CHARACTERS} marks: {seconds:.3f} s")
    assert seconds < 2


def test_forms_in_forms_end_only_with_the_process(tmp_path: Path) -> None:
    """A file of 5 KB that draws 10 forms in each of 10 forms, and so on. No limit of ours sees it."""
    depth = 14
    last = OWN + depth
    forms = {at: form(f"/X{at + 1} Do ".encode() * 10, at + 1) for at in range(OWN, last)}
    path = tmp_path / "TEST-page.pdf"
    path.write_bytes(pdf(b"/X10 Do", "", {**forms, last: form(b"0 0 9 9 re f", 6)}, (OWN,)))

    with pytest.raises(subprocess.TimeoutExpired):
        subprocess.run(
            [sys.executable, "-m", "tests.read_page", str(path)],
            cwd=Path(__file__).parents[1],
            timeout=5,
            check=False,
            stdout=subprocess.DEVNULL,
        )
