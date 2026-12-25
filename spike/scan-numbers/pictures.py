"""Pictures of the TEST- pages for a time measurement on a public machine. They are cleaner than a scan.

  pictures.py make <text.pdf> <folder> <dpi>     one JPEG for each page
  pictures.py check <text.pdf> <pictures.pdf>    the pictures have no text layer, and the text PDF has one
"""
import sys
from pathlib import Path

import pypdfium2


def main() -> None:
    document = pypdfium2.PdfDocument(sys.argv[2])
    if sys.argv[1] == "make":
        folder, dpi = Path(sys.argv[3]), int(sys.argv[4])
        folder.mkdir(parents=True)
        for number, page in enumerate(document, 1):
            picture = page.render(scale=dpi / 72).to_pil().convert("RGB")
            picture.save(folder / f"p{number:03d}.jpg", quality=95)
        print(len(document), "pictures, the last one has", picture.size, "pixels")
        return
    known = [page.get_textpage().count_chars() for page in document]
    found = [page.get_textpage().count_chars() for page in pypdfium2.PdfDocument(sys.argv[3])]
    if len(known) != 40 or min(known) == 0:
        raise SystemExit(f"the check sees no text in the text PDF: {known}")
    if len(found) != 40 or max(found) != 0:
        raise SystemExit(f"the pictures have a text layer or a page is missing: {found}")
    print("40 pages without a text layer; the text PDF has", min(known), "characters or more on each page")


if __name__ == "__main__":
    main()
