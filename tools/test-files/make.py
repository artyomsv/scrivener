"""Writes the made files of testdata/made into a folder. Rules: testdata/README.md.

make.py <folder>
"""

import os
import sys
from collections.abc import Callable
from pathlib import Path

os.environ["SOURCE_DATE_EPOCH"] = "0"  # the date inside each PDF is 1970-01-01

import papers
import pictures


def pdf_of(*parts: Callable) -> bytes:
  pdf, buffer = papers.new_pdf()
  for draw in parts:
    draw(pdf)
  pdf.save()
  return buffer.getvalue()


def made_files() -> dict[str, bytes]:
  letter = pdf_of(papers.letter)
  return {
    "TEST-letter.pdf": letter,
    "TEST-letter-scan.pdf": pictures.scan(letter),
    "TEST-table-photo.jpg": pictures.photo(pictures.render(pdf_of(papers.table))[0]),
    "TEST-several-papers.pdf": pdf_of(papers.letter, papers.table, papers.form),
  }


def main() -> None:
  if len(sys.argv) != 2:
    sys.exit("usage: make.py <folder>")
  folder = Path(sys.argv[1])
  folder.mkdir(parents=True, exist_ok=True)
  for name, data in made_files().items():
    (folder / name).write_bytes(data)
    print(f"{name}: {len(data)} bytes")


if __name__ == "__main__":
  main()
