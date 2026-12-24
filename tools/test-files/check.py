"""Checks the made files in a folder. Prints each fault and ends with exit code 1.

check.py <folder>              the rules of testdata/README.md
check.py <folder> <new files>  also: the folder holds exactly the files that make.py has written
"""

import io
import re
import sys
from pathlib import Path

import pypdfium2
from PIL import Image

import papers
import pictures

MOST_BYTES = 1_000_000  # a small file is enough for a test, and Git keeps each version
# With one of these the TEST line is there. Another text at its place gives about 0.5.
LIKE_THE_LINE = 0.8

# All numbers that a made file may show. What is left after them must hold no digit.
PERMITTED = re.compile(
  r"CHF 0\.0[01](?!\d)|(?<!\d)01\.01\.1970(?!\d)|(?<!\d)1970-01-01(?!\d)"
  r"|TEST-0000(?!\d)|TEST-Strasse 0, 0000 TEST-Ort|Seite \d von \d(?!\d)"
)


def text_faults(text: str) -> list[str]:
  faults = [] if papers.TEST_LINE in text else ["no TEST line"]
  other = [line for line in PERMITTED.sub("", text).splitlines() if re.search(r"\d", line)]
  if other:
    faults.append(f"a number that is not permitted: {other[0].strip()!r}")
  return faults


def line_box() -> tuple[int, int, int, int]:
  scale = pictures.DPI / 72
  top = papers.LINE_TOP - papers.LINE_SIZE
  box = (papers.LEFT - 4, top, papers.LEFT + 330, top + papers.LINE_SIZE + 6)
  return tuple(round(value * scale) for value in box)


def picture_of_the_line() -> Image.Image:
  pdf, buffer = papers.new_pdf()
  papers.test_line(pdf)
  pdf.save()
  return pictures.render(buffer.getvalue())[0]


def likeness(first: Image.Image, second: Image.Image) -> float:
  """The correlation of two pictures of one size: 1.0 is the same, 0.0 has nothing in common."""
  a, b = first.tobytes(), second.tobytes()
  mean_a, mean_b = sum(a) / len(a), sum(b) / len(b)
  both = sum((x - mean_a) * (y - mean_b) for x, y in zip(a, b, strict=True))
  size = sum((x - mean_a) ** 2 for x in a) * sum((y - mean_b) ** 2 for y in b)
  return both / size**0.5 if size else 0.0


def picture_faults(straight: Image.Image) -> list[str]:
  box = line_box()
  found = likeness(straight.crop(box), picture_of_the_line().crop(box))
  return [] if found >= LIKE_THE_LINE else [f"no TEST line in the picture ({found:.2f})"]


def pdf_faults(data: bytes) -> list[str]:
  document = pypdfium2.PdfDocument(data)
  faults = []
  for key, value in document.get_metadata_dict(skip_empty=True).items():
    if value != "TEST" and not value.startswith("D:19700101000000"):
      faults.append(f"{key} is {value!r}")
  texts = [page.get_textpage().get_text_bounded() for page in document]
  document.close()
  for number, (text, picture) in enumerate(zip(texts, pictures.render(data), strict=True), 1):
    found = text_faults(text) if text.strip() else picture_faults(pictures.straight_scan(picture))
    faults += [f"page {number}: {fault}" for fault in found]
  return faults


def photo_faults(data: bytes) -> list[str]:
  picture = Image.open(io.BytesIO(data))
  faults = ["it has EXIF data"] if picture.getexif() else []
  if picture.size != pictures.PHOTO:
    return [*faults, f"another size: {picture.size}"]
  return faults + picture_faults(pictures.straight_photo(picture))


def file_faults(name: str, data: bytes) -> list[str]:
  faults = [] if name.startswith("TEST-") else ["the name does not start with TEST-"]
  if len(data) > MOST_BYTES:
    faults.append(f"{len(data)} bytes, the limit is {MOST_BYTES}")
  if name.endswith(".pdf"):
    return faults + pdf_faults(data)
  if name.endswith(".jpg"):
    return faults + photo_faults(data)
  return [*faults, "a type that make.py does not write"]


def folder_faults(folder: Path) -> list[str]:
  files = sorted(path for path in folder.rglob("*") if path.is_file())
  if not files:
    return ["the folder is empty"]
  return [f"{path.name}: {fault}" for path in files for fault in file_faults(path.name, path.read_bytes())]


def differences(folder: Path, new: Path) -> list[str]:
  old_files, new_files = (
    {path.relative_to(root).as_posix(): path.read_bytes() for path in root.rglob("*") if path.is_file()}
    for root in (folder, new)
  )
  faults = [f"{name}: make.py does not write it" for name in sorted(old_files.keys() - new_files.keys())]
  faults += [f"{name}: it is missing" for name in sorted(new_files.keys() - old_files.keys())]
  both = sorted(old_files.keys() & new_files.keys())
  return faults + [
    f"{name}: make.py writes other bytes" for name in both if old_files[name] != new_files[name]
  ]


def main() -> None:
  if len(sys.argv) not in (2, 3):
    sys.exit("usage: check.py <folder> [<new files>]")
  folder = Path(sys.argv[1])
  faults = folder_faults(folder)
  if len(sys.argv) == 3:
    faults += differences(folder, Path(sys.argv[2]))
  for fault in faults:
    print(f"FAULT {fault}")
  if faults:
    sys.exit(1)
  print(f"ok   {folder}")


if __name__ == "__main__":
  main()
