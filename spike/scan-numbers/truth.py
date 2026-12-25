"""Known text with the place of each character: the truth files of E02-01, checked against the text layer of the PDF.

  truth.py <folder made by make_pages.py> <out.json>
"""
import json
import re
import sys
from pathlib import Path

import pypdfium2


def main() -> None:
    folder, pages = Path(sys.argv[1]), []
    document = pypdfium2.PdfDocument(folder / "sets/s40-text.pdf")
    for index, page in enumerate(document):
        truth = json.loads((folder / f"truth/p{index + 1:03d}.json").read_text("utf-8"))
        layer, height = page.get_textpage(), page.get_height()
        chars = []
        for at in range(layer.count_chars()):
            char = layer.get_text_range(at, 1).replace("\ufffe", "-").replace("\x02", "-")
            if char.strip():
                x0, y0, x1, y1 = layer.get_charbox(at, loose=True)
                chars.append((char, x0, height - y1, x1, height - y0))
        known = re.sub(r"\s", "", "".join(c["text"] for c in truth["cells"]))
        if "".join(c[0] for c in chars) != known:
            raise SystemExit(f"page {index + 1}: truth file and text layer are different")
        cells, at = [], 0
        for cell in truth["cells"]:
            kinds = {}
            for n, number in enumerate(cell["numbers"]):
                begin = cell["text"].index(number["text"], max(kinds, default=-1) + 1)
                kind = "box" if cell["comb"] else number["kind"]
                kinds |= {begin + i: (kind, n) for i, c in enumerate(number["text"])}
            marks = []
            for i, char in enumerate(cell["text"]):
                if char.strip():
                    box = [round(v, 2) for v in chars[at][1:]]
                    kind, n = kinds.get(i, (None, None))
                    marks.append([char, *box, kind, n])
                    at += 1
            cells.append({"box": cell["box"], "size": cell["size"], "chars": marks,
                          "words": [len(w) for w in cell["text"].split()]})
        pages.append({"page": index + 1, "template": truth["template"], "font": truth["font"], "cells": cells})
    Path(sys.argv[2]).write_text(json.dumps(pages, ensure_ascii=False), "utf-8")
    print(len(pages), "pages; truth files and text layer are the same")


if __name__ == "__main__":
    main()
