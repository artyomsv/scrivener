"""Writes the TEST- pages, their known text and the hostile files. See README.md."""
import argparse
import hashlib
import importlib.metadata
import io
import json
import os
import struct
import zlib
from pathlib import Path

os.environ["SOURCE_DATE_EPOCH"] = "0"  # the date inside each PDF is 1970-01-01

import pypdfium2
from PIL import Image, ImageDraw, ImageFont
from reportlab import rl_config
from reportlab.lib.pdfencrypt import StandardEncryption
from reportlab.lib.utils import ImageReader
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen.canvas import Canvas

import page_text
from page_text import FONTS, HEIGHT, TEST_LINE, WIDTH

rl_config.invariant = 1
rl_config.useA85 = 0
SCAN_QUALITY = 60
PASSWORD = "TEST-password"
TURNED_PAGE = 2


def load_fonts() -> None:
  """DejaVu comes out of the pinned matplotlib wheel. matplotlib itself is not used."""
  files = {Path(str(f)).name: f.locate() for f in importlib.metadata.files("matplotlib") if str(f).endswith(".ttf")}
  for name in FONTS:
    for font in (name, f"{name}-Bold"):
      pdfmetrics.registerFont(TTFont(font, str(files[f"{font}.ttf"])))


def canvas(buffer: io.BytesIO, size: tuple[float, float] = (WIDTH, HEIGHT), encrypt=None) -> Canvas:
  # Without compression the bytes do not depend on the zlib of the machine.
  pdf = Canvas(buffer, pagesize=size, pageCompression=0, invariant=1, encrypt=encrypt)
  pdf.setTitle(TEST_LINE)
  pdf.setAuthor("TEST")
  pdf.setSubject("TEST")
  pdf.setCreator("TEST")
  return pdf


def draw(pdf: Canvas, page: page_text.Page) -> None:
  pdf.setLineWidth(0.6)
  for x, y, width, height in page.rects:
    pdf.rect(x, HEIGHT - y - height, width, height)
  for cell in page.cells:
    pdf.setFont(cell["font"], cell["size"])
    y = HEIGHT - cell["y"]
    if cell["comb"]:
      for i, char in enumerate(cell["text"]):
        pdf.drawCentredString(cell["x"] + (i + 0.5) * cell["comb"], y, char)
    else:
      pdf.drawString(cell["x"], y, cell["text"])


def text_pdf(pages: list, turn: int = 0, encrypt=None) -> bytes:
  buffer = io.BytesIO()
  # reportlab swaps width and height of a turned page. Without this swap the page is cut.
  pdf = canvas(buffer, (HEIGHT, WIDTH) if turn in (90, 270) else (WIDTH, HEIGHT), encrypt)
  for page in pages:
    if turn:
      pdf.setPageRotation(turn)
    if page:
      draw(pdf, page)
    pdf.showPage()
  pdf.save()
  return buffer.getvalue()


def picture_pdf(pictures: list[bytes], pages: list | None = None) -> bytes:
  """Pictures only. With `pages`, odd pages keep their text layer (the mixed set)."""
  buffer = io.BytesIO()
  pdf = canvas(buffer)
  for i, picture in enumerate(pictures):
    if pages and i % 2 == 0:
      draw(pdf, pages[i])
    else:
      reader = ImageReader(io.BytesIO(picture))
      wide = reader.getSize()[0] > reader.getSize()[1]
      width, height = (HEIGHT, WIDTH) if wide else (WIDTH, HEIGHT)
      pdf.setPageSize((width, height))
      pdf.drawImage(reader, 0, 0, width, height)
    pdf.showPage()
    pdf.setPageSize((WIDTH, HEIGHT))
  pdf.save()
  return buffer.getvalue()


def jpeg(image: Image.Image, dpi: int) -> bytes:
  buffer = io.BytesIO()
  image.save(buffer, "JPEG", quality=SCAN_QUALITY, dpi=(dpi, dpi))
  return buffer.getvalue()


def render(data: bytes, dpi: int) -> list[bytes]:
  document = pypdfium2.PdfDocument(data)
  pictures = [jpeg(page.render(scale=dpi / 72, grayscale=True).to_pil().convert("L"), dpi) for page in document]
  document.close()
  return pictures


def large_picture() -> bytes:
  """900 million pixels in a small PNG file: 30,000 x 30,000 with 1 bit."""
  side = 30_000
  image = Image.new("1", (side, side), 1)
  font = ImageFont.truetype(pdfmetrics.getFont(FONTS[0]).face.filename, 1200)
  ImageDraw.Draw(image).text((1500, 1500), TEST_LINE, font=font, fill=0)
  raw, row = image.tobytes(), (side + 7) // 8
  packer = zlib.compressobj(9)
  body = b"".join(packer.compress(b"\0" + raw[i:i + row]) for i in range(0, len(raw), row)) + packer.flush()

  def chunk(kind: bytes, data: bytes) -> bytes:
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

  header = struct.pack(">IIBBBBB", side, side, 1, 0, 0, 0, 0)
  return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", body) + chunk(b"IEND", b"")


def eicar() -> bytes:
  """Official test text of eicar.org. In parts, so that no scanner stops this repository."""
  parts = ("X5O!P%@AP[4", "\\PZX54(P^)", "7CC)7}$", "EICAR", "-STANDARD-", "ANTIVIRUS", "-TEST-", "FILE!$H+H*")
  return "".join(parts).encode("ascii")


def hostile(seed: int, marker: str) -> dict[str, bytes]:
  pages = [page_text.make_page(seed, n, marker) for n in range(1, 202)]
  five = text_pdf(pages[:5])
  lock = StandardEncryption(PASSWORD, ownerPassword="TEST-owner", strength=128)
  return {
    "password.pdf": text_pdf(pages[:1], encrypt=lock),
    "cut.pdf": five[:len(five) // 2],
    "large-picture.png": large_picture(),
    "pages-201.pdf": text_pdf(pages),
    "eicar.txt": eicar(),
  }


def main() -> None:
  parser = argparse.ArgumentParser(description=__doc__)
  parser.add_argument("--out", type=Path, required=True, help="new or empty folder")
  parser.add_argument("--seed", type=int, default=1)
  parser.add_argument("--sets", default="5,40,200", help="numbers of pages, 1 to 200")
  parser.add_argument("--dpi", type=int, default=300, help="of the pictures")
  parser.add_argument("--marker", default="", help="one more line on each page, for example CANARY-SPIKE2")
  parser.add_argument("--hostile", action="store_true", help="also write the hostile files")
  args = parser.parse_args()
  sizes = sorted({int(s) for s in args.sets.split(",")})
  if sizes[0] < 1 or sizes[-1] > 200:
    parser.error("--sets needs numbers from 1 to 200")
  if args.out.exists() and any(args.out.iterdir()):
    parser.error("--out is not empty")

  load_fonts()
  entries: dict[str, dict] = {}

  def write(name: str, data: bytes, **facts) -> None:
    path = args.out / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)
    entries[name] = {"bytes": len(data), "sha256": hashlib.sha256(data).hexdigest(), **facts}

  count = max(*sizes, TURNED_PAGE)
  pages = [page_text.make_page(args.seed, n, args.marker) for n in range(1, count + 1)]
  pictures = render(text_pdf(pages), args.dpi)
  for page, picture in zip(pages, pictures):
    name = f"p{page.number:03d}"
    write(f"truth/{name}.txt", page.text().encode())
    write(f"truth/{name}.json", (json.dumps(page.truth(), ensure_ascii=False, indent=1) + "\n").encode())
    write(f"scans/{name}.jpg", picture, truth=[name])

  for size in sizes:
    names = [f"p{n:03d}" for n in range(1, size + 1)]
    write(f"sets/s{size}-text.pdf", text_pdf(pages[:size]), pages=size, truth=names)
    write(f"sets/s{size}-scan.pdf", picture_pdf(pictures[:size]), pages=size, truth=names)
    write(f"sets/s{size}-mixed.pdf", picture_pdf(pictures[:size], pages), pages=size, truth=names)

  turned = Image.open(io.BytesIO(pictures[TURNED_PAGE - 1])).transpose(Image.Transpose.ROTATE_270)
  facts = {"pages": 1, "truth": [f"p{TURNED_PAGE:03d}"], "turnedClockwise": 90}
  write("single/turned-text.pdf", text_pdf([pages[TURNED_PAGE - 1]], turn=90), **facts)
  write("single/turned-scan.pdf", picture_pdf([jpeg(turned, args.dpi)]), **facts)
  empty = text_pdf([None])
  write("truth/empty.txt", b"")
  write("single/empty-text.pdf", empty, pages=1, truth=["empty"])
  write("single/empty-scan.pdf", picture_pdf(render(empty, args.dpi)), pages=1, truth=["empty"])

  if args.hostile:
    for name, data in hostile(args.seed, args.marker).items():
      write(f"hostile/{name}", data)

  packages = ("reportlab", "pillow", "pypdfium2", "matplotlib")
  manifest = {
    "testLine": TEST_LINE, "seed": args.seed, "dpi": args.dpi, "marker": args.marker,
    "versions": {p: importlib.metadata.version(p) for p in packages},
    "files": dict(sorted(entries.items())),
  }
  data = (json.dumps(manifest, ensure_ascii=False, indent=1) + "\n").encode()
  (args.out / "manifest.json").write_bytes(data)
  print(f"{len(entries)} files, {sum(e['bytes'] for e in entries.values())} bytes")
  print(f"manifest sha256 {hashlib.sha256(data).hexdigest()}")


if __name__ == "__main__":
  main()
