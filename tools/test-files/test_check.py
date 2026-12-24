"""The checks find planted faults, and make.py writes the same bytes each time."""

import io
import os
import subprocess
import sys
import tempfile
import unittest
from collections.abc import Callable
from pathlib import Path
from unittest import mock

from PIL import Image, ImageDraw

import check
import make
import papers
import pictures

MADE = make.made_files()


def page(draw: Callable) -> bytes:
  """One page with the TEST line and what the caller draws."""
  pdf, buffer = papers.new_pdf()
  draw(pdf)
  papers.end_page(pdf, 1, 1)
  pdf.save()
  return buffer.getvalue()


def page_with(text: str) -> bytes:
  return page(lambda pdf: papers.write(pdf, papers.LEFT, 200, text))


def without_line() -> object:
  return mock.patch.object(papers, "test_line", lambda _: None)


class CheckTest(unittest.TestCase):
  def assert_fault(self, text: str, name: str, data: bytes) -> None:
    faults = check.file_faults(name, data)
    self.assertEqual(1, len(faults), faults)
    self.assertIn(text, faults[0])

  def test_the_made_files_have_no_fault(self) -> None:
    self.assertEqual(4, len(MADE))
    for name, data in MADE.items():
      self.assertEqual([], check.file_faults(name, data), name)

  def test_a_page_without_the_line_is_found(self) -> None:
    with without_line():
      letter = make.pdf_of(papers.letter)
      table = make.pdf_of(papers.table)
    self.assertEqual(
      ["page 1: no TEST line", "page 2: no TEST line"],
      check.file_faults("TEST-letter.pdf", letter),
    )
    scan = check.file_faults("TEST-scan.pdf", pictures.scan(letter))
    self.assertEqual(2, len(scan), scan)
    self.assertIn("page 2: no TEST line in the picture", scan[1])
    photo = pictures.photo(pictures.render(table)[0])
    self.assert_fault("no TEST line in the picture", "TEST-photo.jpg", photo)

  def test_one_page_without_the_line_does_not_hide(self) -> None:
    pdf, buffer = papers.new_pdf()
    papers.table(pdf)
    with without_line():
      papers.form(pdf)
    pdf.save()
    self.assert_fault("page 2: no TEST line", "TEST-a.pdf", buffer.getvalue())

  def test_an_empty_page_is_found(self) -> None:
    pdf, buffer = papers.new_pdf()
    pdf.showPage()
    pdf.save()
    self.assert_fault("no TEST line in the picture", "TEST-a.pdf", buffer.getvalue())

  def test_another_text_at_the_place_of_the_line_is_found(self) -> None:
    with mock.patch.object(papers, "TEST_LINE", "REAL PAPER, AND A NICE DOCUMENT"):
      table = make.pdf_of(papers.table)
    photo = pictures.photo(pictures.render(table)[0])
    self.assert_fault("no TEST line in the picture", "TEST-photo.jpg", photo)

  def test_a_covered_line_is_found(self) -> None:
    picture = Image.open(io.BytesIO(MADE["TEST-table-photo.jpg"]))
    ImageDraw.Draw(picture).rectangle((0, 0, picture.width, 340), fill="white")
    self.assert_fault("no TEST line in the picture", "TEST-photo.jpg", pictures.as_jpeg(picture))

  def test_each_other_number_is_found(self) -> None:
    for text in (
      "CHF 9.00", "CHF 0.02", "CHF 0.011", "CHF 10.01", "0.01", "01.01.1971", "1970-01-02", "11970-01-01",
      "TEST-00001", "756.0000", "8000 TEST-Ort", "Seite 1 von 10",
    ):  # fmt: skip
      with self.subTest(text):
        self.assert_fault("a number that is not permitted", "TEST-a.pdf", page_with(text))

  def test_each_permitted_number_passes(self) -> None:
    for text in ("CHF 0.00", "CHF 0.01.", "01.01.1970", "1970-01-01", "TEST-0000"):
      with self.subTest(text):
        self.assertEqual([], check.file_faults("TEST-a.pdf", page_with(text)))

  def test_names_types_and_sizes(self) -> None:
    self.assert_fault("does not start with TEST-", "letter.pdf", MADE["TEST-letter.pdf"])
    self.assert_fault("a type that make.py does not write", "TEST-a.txt", b"TEST")
    self.assert_fault("the limit is", "TEST-a.pdf", MADE["TEST-letter.pdf"] + b"\n" * check.MOST_BYTES)

  def test_data_about_the_file_is_found(self) -> None:
    self.assert_fault("Author is", "TEST-a.pdf", page(lambda pdf: pdf.setAuthor("CANARY-")))
    other_day = MADE["TEST-letter.pdf"].replace(b"D:19700101", b"D:19710101")
    self.assertEqual(2, len(check.file_faults("TEST-a.pdf", other_day)))
    picture = Image.open(io.BytesIO(MADE["TEST-table-photo.jpg"]))
    exif = Image.Exif()
    exif[0x0110] = "CANARY-"
    buffer = io.BytesIO()
    picture.save(buffer, "JPEG", exif=exif)
    self.assert_fault("it has EXIF data", "TEST-photo.jpg", buffer.getvalue())


class FolderTest(unittest.TestCase):
  def setUp(self) -> None:
    folder = tempfile.TemporaryDirectory()
    self.addCleanup(folder.cleanup)
    self.first, self.second = Path(folder.name) / "first", Path(folder.name) / "second"

  def write(self, folder: Path, seed: str) -> None:
    program = [sys.executable, str(Path(make.__file__)), str(folder)]
    environment = {**os.environ, "PYTHONHASHSEED": seed, "TZ": f"TEST{seed}"}
    subprocess.run(program, check=True, stdout=subprocess.DEVNULL, env=environment)  # noqa: S603

  def test_two_runs_write_the_same_bytes(self) -> None:
    self.write(self.first, "1")
    self.write(self.second, "2")
    self.assertEqual([], check.differences(self.first, self.second))
    self.assertEqual([], check.folder_faults(self.first))
    self.assertEqual(4, len(list(self.first.iterdir())))

  def test_each_difference_is_found(self) -> None:
    for folder in (self.first, self.second):
      folder.mkdir()
      (folder / "TEST-same").write_bytes(b"TEST")
    (self.first / "TEST-old").write_bytes(b"TEST")
    (self.second / "TEST-new").write_bytes(b"TEST")
    (self.first / "TEST-changed").write_bytes(b"TEST-1")
    (self.second / "TEST-changed").write_bytes(b"TEST-2")
    self.assertEqual(
      [
        "TEST-old: make.py does not write it",
        "TEST-new: it is missing",
        "TEST-changed: make.py writes other bytes",
      ],
      check.differences(self.first, self.second),
    )

  def test_an_empty_folder_is_a_fault(self) -> None:
    self.first.mkdir()
    self.assertEqual(["the folder is empty"], check.folder_faults(self.first))


if __name__ == "__main__":
  unittest.main()
