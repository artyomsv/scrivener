"""Makes a scan and a photo from pages with a text layer, and straightens them again for the checks."""

import io
import random

import pypdfium2
from PIL import Image, ImageChops
from reportlab.lib.utils import ImageReader

from papers import HEIGHT, WIDTH, new_pdf

DPI = 150
PAGE = (round(WIDTH * DPI / 72), round(HEIGHT * DPI / 72))
SCAN_ANGLE = 0.4  # degrees
PHOTO = (1400, 1900)
# Where the corners of the page are in the photo: left top, right top, right bottom, left bottom.
CORNERS = ((130.0, 110.0), (1290.0, 150.0), (1330.0, 1790.0), (70.0, 1760.0))
SEED = 1970

Points = tuple[tuple[float, float], ...]


def render(data: bytes) -> list[Image.Image]:
  document = pypdfium2.PdfDocument(data)
  pages = [
    page.render(scale=DPI / 72, grayscale=True).to_pil().convert("L").resize(PAGE) for page in document
  ]
  document.close()
  return pages


def with_noise(image: Image.Image, share: float) -> Image.Image:
  width, height = image.size
  noise = Image.frombytes("L", image.size, random.Random(SEED).randbytes(width * height))
  return Image.blend(image, noise, share)


def as_jpeg(image: Image.Image) -> bytes:
  buffer = io.BytesIO()
  image.save(buffer, "JPEG", quality=60, dpi=(DPI, DPI))
  return buffer.getvalue()


def scan(data: bytes) -> bytes:
  """The same pages as pictures without a text layer, a little crooked and with noise."""
  pdf, buffer = new_pdf()
  for page in render(data):
    crooked = page.rotate(SCAN_ANGLE, Image.Resampling.BICUBIC, fillcolor=255)
    picture = ImageReader(io.BytesIO(as_jpeg(with_noise(crooked, 0.04))))
    pdf.drawImage(picture, 0, 0, WIDTH, HEIGHT)
    pdf.showPage()
  pdf.save()
  return buffer.getvalue()


def straight_scan(page: Image.Image) -> Image.Image:
  return page.rotate(-SCAN_ANGLE, Image.Resampling.BICUBIC, fillcolor=255)


def photo(page: Image.Image) -> bytes:
  """The page on a grey table, seen from the side, with light from above."""
  size = page.size
  view = perspective(CORNERS, rectangle(size))
  picture = page.transform(PHOTO, Image.Transform.PERSPECTIVE, view, Image.Resampling.BICUBIC, fillcolor=95)
  light = Image.linear_gradient("L").resize(PHOTO).point([255 - value // 4 for value in range(256)])
  grey = with_noise(ImageChops.multiply(picture, light), 0.05)
  warm = Image.merge(
    "RGB",
    (
      grey,
      grey.point([value * 97 // 100 for value in range(256)]),
      grey.point([value * 90 // 100 for value in range(256)]),
    ),
  )
  return as_jpeg(warm)


def straight_photo(picture: Image.Image) -> Image.Image:
  view = perspective(rectangle(PAGE), CORNERS)
  return picture.convert("L").transform(PAGE, Image.Transform.PERSPECTIVE, view, Image.Resampling.BICUBIC)


def rectangle(size: tuple[int, int]) -> Points:
  width, height = float(size[0]), float(size[1])
  return ((0.0, 0.0), (width, 0.0), (width, height), (0.0, height))


def perspective(seen: Points, source: Points) -> list[float]:
  """The eight numbers with which Pillow finds the source point of each seen point."""
  rows = []
  for (x, y), (u, v) in zip(seen, source, strict=True):
    rows.append([x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u])
    rows.append([0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v])
  return solve(rows)


def solve(rows: list[list[float]]) -> list[float]:
  """Gauss-Jordan. The last number of a row is its right side."""
  for column in range(len(rows)):
    best = max(range(column, len(rows)), key=lambda row: abs(rows[row][column]))
    rows[column], rows[best] = rows[best], rows[column]
    pivot = [value / rows[column][column] for value in rows[column]]
    rows = [
      pivot if row == column else [a - rows[row][column] * b for a, b in zip(rows[row], pivot, strict=True)]
      for row in range(len(rows))
    ]
  return [row[-1] for row in rows]
