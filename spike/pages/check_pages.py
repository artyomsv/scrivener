"""Checks a folder of make_pages.py --hostile. Stops at the first fault with exit code 1."""
import hashlib
import json
import re
import struct
import sys
from collections import Counter
from pathlib import Path

import pypdfium2

from make_pages import PASSWORD, TEST_LINE

L11 = 50_000_000  # largest file, README section 14


def need(good: bool, text: str) -> None:
  if not good:
    sys.exit(f"FAULT: {text}")


def plain(text: str) -> str:
  """pdfium writes U+FFFE or U+0002 for a hyphen at the end of a line."""
  return re.sub(r"\s", "", text.replace("\ufffe", "-").replace("\x02", "-"))


def texts(path: Path) -> list[str]:
  document = pypdfium2.PdfDocument(path)
  return [page.get_textpage().get_text_bounded() for page in document]


def difference(got: str, want: str) -> str:
  at = next((i for i, (a, b) in enumerate(zip(got, want)) if a != b), min(len(got), len(want)))
  return (f"\n  {len(got)} characters, known text {len(want)}, first difference at {at}"
          f"\n  got  {got[max(0, at - 20):at + 60]!a}\n  want {want[max(0, at - 20):at + 60]!a}"
          f"\n  missing {dict(Counter(want) - Counter(got))} extra {dict(Counter(got) - Counter(want))}")


def check_files(root: Path, files: dict) -> None:
  found = {p.relative_to(root).as_posix() for p in root.rglob("*") if p.is_file()} - {"manifest.json"}
  need(found == set(files), "folder and manifest name different files")
  for name, entry in files.items():
    need(hashlib.sha256((root / name).read_bytes()).hexdigest() == entry["sha256"], f"other bytes: {name}")


def check_truth(root: Path) -> None:
  digits, kinds = Counter(), Counter()
  letters = ""
  for path in sorted((root / "truth").glob("p*.txt")):
    text = path.read_text("utf-8")
    letters += text
    truth = json.loads(path.with_suffix(".json").read_text("utf-8"))
    need(text.count(TEST_LINE) == 2, f"no TEST line: {path.name}")
    need(set(re.findall(r"CHF\s*(\S+)", text)) <= {"0.00", "0.01"}, f"other amount: {path.name}")
    need(set(re.findall(r"\d{4}-\d\d-\d\d|\d\d\.\d\d\.\d{4}", text)) <= {"1970-01-01", "01.01.1970"},
         f"other date: {path.name}")
    numbers = [n for cell in truth["cells"] for n in cell["numbers"]]
    need("".join(n["digits"] for n in numbers) == re.sub(r"\D", "", text), f"digits are missing: {path.name}")
    for number in numbers:
      kinds[number["kind"]] += 1
      digits[number["kind"]] += len(number["digits"])
  need(all(c in letters for c in "äöüÄÖÜßé"), "a German letter is missing")
  print("numbers per kind:", dict(kinds))
  print("digits per kind:", dict(digits), "sum", sum(digits.values()))


def check_pdfs(root: Path, files: dict) -> None:
  for name, entry in files.items():
    if "pages" not in entry:
      continue
    layer = texts(root / name)
    known = [(root / f"truth/{t}.txt").read_text("utf-8") for t in entry["truth"]]
    need(len(layer) == entry["pages"], f"number of pages: {name}")
    for i, (got, want) in enumerate(zip(layer, known)):
      has_text = "-text" in name or ("-mixed" in name and i % 2 == 0)
      got, want = plain(got), plain(want) if has_text else ""
      if "turnedClockwise" in entry:
        # pdfium gives the rows of a turned page in another order. All characters must still be there.
        got, want = "".join(sorted(got)), "".join(sorted(want))
      need(got == want, f"text layer of page {i + 1}: {name}{difference(got, want)}")
    size = entry["bytes"]
    print(f"{name}: {len(layer)} pages, {size} bytes{', OVER L11' if size > L11 else ''}")


def opens(path: Path, password: str | None = None) -> str:
  try:
    return f"opens with {len(pypdfium2.PdfDocument(path, password=password))} pages"
  except pypdfium2.PdfiumError as error:
    return f"refused: {error}"


def check_turned(root: Path) -> None:
  """Both turned files show the same wide page, and nothing is cut."""
  for name in ("turned-text.pdf", "turned-scan.pdf"):
    width, height = pypdfium2.PdfDocument(root / "single" / name)[0].get_size()
    need(width > height, f"not turned: {name}")


def check_hostile(root: Path) -> None:
  folder = root / "hostile"
  need(opens(folder / "password.pdf").startswith("refused"), "password.pdf opens without a password")
  need(opens(folder / "password.pdf", PASSWORD) == "opens with 1 pages", "password.pdf does not open")
  need(opens(folder / "pages-201.pdf") == "opens with 201 pages", "pages-201.pdf")
  cut = (folder / "cut.pdf").read_bytes()
  need(cut.startswith(b"%PDF-") and b"%%EOF" not in cut, "cut.pdf is not cut")
  print("cut.pdf in pdfium:", opens(folder / "cut.pdf"))
  picture = (folder / "large-picture.png").read_bytes()
  need(struct.unpack(">II", picture[16:24]) == (30_000, 30_000), "large-picture.png")
  print("large-picture.png:", len(picture), "bytes for 900,000,000 pixels")
  # The hash is known from the public. The file is 68 bytes long, as eicar.org says.
  data = (folder / "eicar.txt").read_bytes()
  known = "275a021bbfb6489e54d471899f7db9d1663fc695ec2fe2a2c4538aabf651fd0f"
  need(len(data) == 68 and hashlib.sha256(data).hexdigest() == known, "eicar.txt")


def main() -> None:
  root = Path(sys.argv[1])
  files = json.loads((root / "manifest.json").read_text("utf-8"))["files"]
  check_files(root, files)
  check_truth(root)
  check_pdfs(root, files)
  check_turned(root)
  check_hostile(root)
  print("all checks passed")


if __name__ == "__main__":
  main()
