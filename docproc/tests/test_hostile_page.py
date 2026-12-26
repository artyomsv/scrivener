"""T-DOC-17: a page with far too much on it ends before the time of L46, or its process is killed."""

import json
import subprocess
import sys
import time
import unicodedata
from pathlib import Path
from typing import Any

import pytest

from docproc.page_text import MAX_CHARACTERS, MAX_WORDS
from docproc.pdf_page import MAX_NOTES, MAX_PARTS
from tests.pdfs import OWN, form, pdf, text

PAGE_TIME = 120  # L46
MAX_MEGABYTES = 1024
MARKS = "\u0301\u0323"  # one above the letter, one below it


def show(line: str) -> None:
    """The numbers are in the log of each run, also of a green one."""
    assert sys.__stdout__
    print(f"\nmeasured: {line}", file=sys.__stdout__, flush=True)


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
    show(f"{name}, {len(data)} bytes: {found}")
    assert found["megabytes"] < MAX_MEGABYTES
    return found


def lines(count: int, words: str) -> bytes:
    """Many lines one under the other, so small that all are on the page."""
    step = 800 / count
    return b"".join(
        text(20, 820 - at * step, words, size=2.5, turn=".2 0 0 1") for at in range(count)
    )


@pytest.mark.covers("NFR-24")
def test_many_characters_are_read(tmp_path: Path) -> None:
    found = read(tmp_path, "many characters", pdf(lines(199, "TEST " * 200)))

    assert found["choice"] == "TEXT_LAYER"
    assert MAX_CHARACTERS * 0.9 < found["characters"] < MAX_CHARACTERS


def test_a_large_table_is_read(tmp_path: Path) -> None:
    rows = b"".join(
        text(20 + 13 * column, 820 - 0.64 * row, "0.01", size=2, turn="1 0 0 .3")
        for row in range(1200)
        for column in range(40)
    )
    found = read(tmp_path, "a table with 1,200 rows and 40 columns", pdf(rows, page=""))

    assert found["choice"] == "TEXT_LAYER"
    assert 40_000 < found["words"] < MAX_WORDS


@pytest.mark.parametrize(
    ("name", "data"),
    [
        ("too many characters", pdf(lines(1000, "TEST " * 200))),
        ("too many words", pdf(lines(199, "T " * 500))),
        ("too many pictures", pdf(b"9 0 0 9 9 9 cm " + b"/X6 Do " * (MAX_PARTS + 1))),
        ("too many lines", pdf(b"0 0 9 9 re f " * (MAX_PARTS + 1))),
        (
            "too many notes",
            pdf(
                b"",
                f"/Annots [{f'{OWN} 0 R ' * (MAX_NOTES + 1)}]",
                {OWN: b"<< /Type /Annot /Subtype /Link /Rect [0 0 9 9] >>"},
            ),
        ),
    ],
    ids=lambda value: value if isinstance(value, str) else "",
)
def test_a_page_with_too_much_needs_ocr(tmp_path: Path, name: str, data: bytes) -> None:
    assert read(tmp_path, name, data)["choice"] == "OCR"


def test_a_word_of_letter_marks(tmp_path: Path) -> None:
    """One long line on a very wide page: a PDF reader leaves out what stands on one place."""
    word = b"BT /M 10 Tf 1 Tc 9 700 Td (" + b"AB" * 99_000 + b") Tj ET"
    found = read(tmp_path, "a word of marks", pdf(word, "/MediaBox [0 0 2000000 842]"))

    assert found["choice"] == "TEXT_LAYER"
    assert (found["words"], found["characters"] > MAX_CHARACTERS * 0.9) == (1, True)


def test_nfc_of_many_marks_is_fast() -> None:
    """Python 3.12.13 needs 23 seconds for this, because the time grew with the square."""
    begin = time.monotonic()
    unicodedata.normalize("NFC", "a" + MARKS * (MAX_CHARACTERS // 2))
    seconds = time.monotonic() - begin

    show(f"NFC of {MAX_CHARACTERS} marks: {seconds:.3f} s")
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
