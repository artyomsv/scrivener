"""Counts wrong, missing and extra digits of an OCR run against the known text.

  compare.py self-test <truth.json>
  compare.py count <truth.json> <runs for the places.jsonl,with commas> <out folder> <run.jsonl> [...]

Not by reading order: each text of an engine is put on its place on the page. A projection from scan to page is
fitted on words and lines that occur once (from the given runs together, the same for all engines). A text belongs to the known line on
the same place. Only inside of one line the characters are compared, from left to right. So another order of
columns, cells or blocks is no error.

  wrong    the known digit was read as another digit
  missing  the known digit was not read, or read as a letter or sign
  extra    a digit was read where no digit is
"""
import json
import random
import statistics
import sys
from collections import Counter, defaultdict
from pathlib import Path

import numpy

AMOUNTS = ("amount", "decimal")
WEAK_PAGES = {16, 20, 26, 27}
LIMIT = 80


def homography(source: numpy.ndarray, target: numpy.ndarray) -> numpy.ndarray:
    def norm(points):
        middle, spread = points.mean(0), points.std() or 1
        return numpy.array([[1 / spread, 0, -middle[0] / spread], [0, 1 / spread, -middle[1] / spread], [0, 0, 1]])
    a, b = norm(source), norm(target)
    s, t = apply(a, source), apply(b, target)
    rows = []
    for (x, y), (u, v) in zip(s, t):
        rows += [[-x, -y, -1, 0, 0, 0, u * x, u * y, u], [0, 0, 0, -x, -y, -1, v * x, v * y, v]]
    h = numpy.linalg.svd(numpy.array(rows))[2][-1].reshape(3, 3)
    return numpy.linalg.inv(b) @ h @ a


def apply(matrix: numpy.ndarray, points: numpy.ndarray) -> numpy.ndarray:
    out = numpy.c_[points, numpy.ones(len(points))] @ matrix.T
    return out[:, :2] / out[:, 2:]


class Places:
    """From the scan to the known page: one projection, then the middle shift of the 5 nearest words."""

    def __init__(self, page: dict, *runs: list) -> None:
        known = defaultdict(list)
        for cell in page["cells"]:
            at, parts = 0, [cell["chars"]] if len(cell["words"]) > 1 else []
            for length in cell["words"]:
                parts.append(cell["chars"][at:at + length])
                at += length
            for part in parts:
                known["".join(c[0] for c in part)].append(
                    ((part[0][1] + part[-1][3]) / 2, statistics.mean((c[2] + c[4]) / 2 for c in part)))
        both = []
        for cells in runs:
            seen = defaultdict(list)
            for text, _, *corners in cells:
                seen[text.replace(" ", "")].append((statistics.mean(corners[::2]), statistics.mean(corners[1::2])))
            both += [(seen[w][0], known[w][0]) for w in known if len(known[w]) == 1 and len(seen.get(w, [])) == 1 and len(w) > 1]
        self.source = numpy.array([b[0] for b in both])
        self.target = numpy.array([b[1] for b in both])
        if len(both) < 8:
            raise SystemExit(f"page {page['page']}: only {len(both)} words to find the places")
        rnd, best = random.Random(1), None
        for _ in range(300):
            pick = rnd.sample(range(len(both)), 4)
            try:
                error = self._errors(homography(self.source[pick], self.target[pick]))
            except numpy.linalg.LinAlgError:
                continue
            good = error < 6
            if best is None or good.sum() > best.sum():
                best = good
        for _ in range(3):
            self.matrix = homography(self.source[best], self.target[best])
            best = self._errors(self.matrix) < 6
        self.source, self.target = self.source[best], self.target[best]
        self.shift = self.target - apply(self.matrix, self.source)
        self.words, self.worst = int(best.sum()), float(numpy.abs(self.shift).max())

    def _errors(self, matrix):
        with numpy.errstate(all="ignore"):
            return numpy.nan_to_num(numpy.linalg.norm(apply(matrix, self.source) - self.target, axis=1), nan=1e9)

    def __call__(self, corners: list[float]) -> tuple[float, float, float]:
        """Left, right and middle height on the known page."""
        points = apply(self.matrix, numpy.array(corners).reshape(4, 2))
        middle = numpy.array([[statistics.mean(corners[::2]), statistics.mean(corners[1::2])]])
        near = numpy.argsort(numpy.linalg.norm(self.source - middle, axis=1))[:5]
        points = points + numpy.median(self.shift[near], axis=0)
        return points[:, 0].min(), points[:, 0].max(), points[:, 1].mean()


def assign(page: dict, cells: list, places) -> tuple[list, list]:
    """Groups of known cells with the texts on them, and the texts that are on no known cell."""
    count = len(page["cells"])
    parent, belongs, nowhere = list(range(count)), [], []

    def root(i):
        while parent[i] != i:
            i = parent[i]
        return i

    for cell in cells:
        left, right, height = places(cell[2:])
        fits = []
        for i, known in enumerate(page["cells"]):
            x0, y0, x1, y1 = known["box"]
            common = min(right, x1) - max(left, x0)
            if common > 0.5 * min(right - left, x1 - x0):
                fits.append((abs(height - (y0 + y1) / 2), i))
        fits = [f for f in fits if f[0] < 0.75 * page["cells"][f[1]]["size"] + 1]
        if not fits:
            nowhere.append(cell)
            continue
        nearest = min(fits)[0]
        chosen = [i for d, i in fits if d < nearest + 2]
        for i in chosen[1:]:
            parent[root(i)] = root(chosen[0])
        belongs.append((chosen[0], left, cell))
    groups = defaultdict(lambda: ([], []))
    for i in range(count):
        groups[root(i)][0].append(i)
    for i, left, cell in belongs:
        groups[root(i)][1].append((left, cell))
    return [(sorted(known, key=lambda i: page["cells"][i]["box"][0]), [c for _, c in sorted(read, key=lambda r: r[0])])
            for known, read in groups.values()], nowhere


def align(known: str, read: str) -> list[tuple[int | None, int | None]]:
    """Cheapest way from one text to the other. A digit for a letter costs more than a digit for a digit."""
    def change(a, b):
        return 0 if a == b else 1 if a.isdigit() == b.isdigit() else 1.5
    rows = [[j for j in range(len(read) + 1)]]
    for i, a in enumerate(known, 1):
        row = [i]
        for j, b in enumerate(read, 1):
            row.append(min(rows[-1][j - 1] + change(a, b), rows[-1][j] + 1, row[-1] + 1))
        rows.append(row)
    pairs, i, j = [], len(known), len(read)
    while i or j:
        if i and j and rows[i][j] == rows[i - 1][j - 1] + change(known[i - 1], read[j - 1]):
            i, j = i - 1, j - 1
            pairs.append((i, j))
        elif i and rows[i][j] == rows[i - 1][j] + 1:
            i -= 1
            pairs.append((i, None))
        else:
            j -= 1
            pairs.append((None, j))
    return pairs[::-1]


def is_digit(char: str) -> bool:
    return char in "0123456789"


def compare_page(page: dict, cells: list, places) -> tuple[list, list, list]:
    """Digits [page, kind, known, state, read, confidence], extra digits [page, kind, digit, confidence], numbers."""
    digits, extras, numbers = [], [], []
    number_of_page = page["page"]
    groups, nowhere = assign(page, cells, places)
    for text, confidence, *_ in nowhere:
        extras += [[number_of_page, "none", c, confidence] for c in text if is_digit(c)]
    for members, texts in groups:
        known = [(c, i) for i in members for c in page["cells"][i]["chars"]]
        read = [(c, t[1]) for t in texts for c in t[0] if c.strip()]
        pairs = align("".join(c[0][0] for c in known), "".join(c[0] for c in read))
        state = defaultdict(lambda: {"ok": True, "confidence": [], "read": ""})
        for at, (i, j) in enumerate(pairs):
            char, confidence = read[j] if j is not None else ("", None)
            if i is None or not is_digit(known[i][0][0]):
                near = [known[p[0]] for p in pairs[max(0, at - 1):at + 2] if p[0] is not None]
                near = [((k[1], k[0][6]), k[0][5]) for k in near if k[0][5]]
                if char and is_digit(char):
                    extras.append([number_of_page, near[0][1] if near else "none", char, confidence])
                    if near:
                        state[near[0][0]]["ok"] = False
            if i is None:
                continue
            (right, *_, kind, n), cell = known[i]
            if kind is None:
                continue
            entry = state[cell, n]
            entry["kind"] = kind
            entry["read"] += char
            if confidence is not None:
                entry["confidence"].append(confidence)
            if is_digit(right):
                what = "right" if char == right else "wrong" if char and is_digit(char) else "missing"
                digits.append([number_of_page, kind, right, what, char, confidence])
                entry["ok"] &= what == "right"
            elif right == "." and kind in AMOUNTS:
                entry["ok"] &= char == "."
        numbers += [[number_of_page, e["kind"], e["ok"], min(e["confidence"], default=None), e["read"]]
                    for e in state.values() if "kind" in e]
    return digits, extras, numbers


def perfect(page: dict) -> list:
    """What an engine without any error gives: words with confidence 99, on a crooked page, in a random order."""
    cells = []
    for cell in page["cells"]:
        at = 0
        for length in cell["words"]:
            part = cell["chars"][at:at + length]
            at += length
            x0, x1 = part[0][1], part[-1][3]
            y0, y1 = min(c[2] for c in part), max(c[4] for c in part)
            corners = [x0, y1, x1, y1, x1, y0, x0, y0]
            crooked = [(0.95 * v + 0.01 * corners[i + 1] + 4) if i % 2 == 0 else (0.96 * v - 0.015 * corners[i - 1] + 9)
                       for i, v in enumerate(corners)]
            cells.append(["".join(c[0] for c in part), 99.0, *crooked])
    random.Random(page["page"]).shuffle(cells)
    return cells


def self_test(pages: list) -> None:
    def run(change=lambda number, cells: None, some=pages):
        digits, extras, numbers = [], [], []
        for page in some:
            cells = perfect(page)
            places = Places(page, cells)
            change(page["page"], cells)
            for total, part in zip((digits, extras, numbers), compare_page(page, cells, places)):
                total += part
        states = Counter(d[3] for d in digits)
        return states["wrong"], states["missing"], len(extras), sum(not n[2] for n in numbers), digits, extras

    clean = run()
    if clean[:4] != (0, 0, 0, 0):
        raise SystemExit(f"errors in a text without errors: {clean[:4]}")
    print(f"no error in {len(clean[4])} digits in a random order")

    def edit(number, test, new, confidence=99.0):
        def change(page, cells):
            if page == number:
                cell = next(c for c in cells if test(c[0]))
                cell[0], cell[1] = new(cell[0]), confidence
        return change

    def decimal(text):
        return "." in text and "'" in text and text[0] in "123456789" and len(text) > 7
    plus = str.maketrans("0123456789", "1234567890")
    planted = {
        "one wrong digit in an amount": (edit(1, decimal, lambda t: t[0].translate(plus) + t[1:], 91.0), (1, 0, 0, 1)),
        "one missing digit": (edit(1, decimal, lambda t: t[1:]), (0, 1, 0, 1)),
        "one extra digit": (edit(1, decimal, lambda t: t + "7"), (0, 0, 1, 1)),
        "a digit read as a letter": (edit(3, lambda t: t.startswith("TEST-PAGE"), lambda t: t.replace("0003", "O003")), (0, 1, 0, 1)),
        "a lost point in an amount": (edit(1, decimal, lambda t: t.replace(".", "")), (0, 0, 0, 1)),
        "a letter read as a digit": (edit(1, lambda t: t == "TEST-Absender", lambda t: "TE5T-Absender"), (0, 0, 1, 0)),
        "a number that is not on the page": (lambda n, c: c.append(["42", 50.0, 500, 20, 520, 20, 520, 10, 500, 10]) if n == 2 else None, (0, 0, 2, 0)),
    }
    for name, (change, expected) in planted.items():
        found = run(change, pages[:3])
        if found[:4] != expected:
            raise SystemExit(f"{name}: expected {expected}, found {found[:4]}")
        print("planted and found:", name)
    wrong = [d for d in run(planted["one wrong digit in an amount"][0], pages[:3])[4] if d[3] == "wrong"]
    if wrong[0][1] != "decimal" or wrong[0][5] != 91.0:
        raise SystemExit(f"kind or confidence is lost: {wrong}")


def table(digits: list, extras: list, pages: set) -> dict:
    out = {}
    kinds = {"all": None, "amounts": AMOUNTS, "amount CHF 0.00/0.01": ("amount",), "decimal": ("decimal",), "box": ("box",),
             "reference": ("reference",), "count": ("count",), "date": ("date",),
             "all without boxes": ("amount", "decimal", "reference", "count", "date", "none")}
    for name, kind in kinds.items():
        mine = [d for d in digits if d[0] in pages and (kind is None or d[1] in kind)]
        more = [e for e in extras if e[0] in pages and (kind is None or e[1] in kind)]
        states = Counter(d[3] for d in mine)
        n = len(mine)
        out[name] = {
            "digits": n, "wrong": states["wrong"], "missing": states["missing"], "extra": len(more),
            **{f"{k}_per_1000": round(1000 * v / max(n, 1), 2) for k, v in
               (("wrong", states["wrong"]), ("missing", states["missing"]), ("extra", len(more)))},
            "wrong_conf_80_or_more": sum(d[3] == "wrong" and d[5] >= LIMIT for d in mine),
            "extra_conf_80_or_more": sum(e[3] >= LIMIT for e in more),
            "right_conf_below_80": sum(d[3] == "right" and d[5] < LIMIT for d in mine)}
    return out


def value_table(numbers: list, pages: set) -> dict:
    out = {}
    for name, kinds in (("all", None), ("amounts", AMOUNTS), ("box", ("box",)), ("reference", ("reference",))):
        mine = [n for n in numbers if n[0] in pages and (kinds is None or n[1] in kinds)]
        bad = [n for n in mine if not n[2]]
        out[name] = {"values": len(mine), "not_right": len(bad), "not_right_and_nothing_read": sum(n[3] is None for n in bad),
                     "not_right_conf_80_or_more": sum(n[3] is not None and n[3] >= LIMIT for n in bad),
                     "right_conf_below_80": sum(n[2] and n[3] < LIMIT for n in mine),
                     "limits": {str(t): [sum(n[3] is not None and n[3] < t for n in bad), sum(n[2] and n[3] < t for n in mine)]
                                for t in (50, 60, 70, 80, 85, 90, 95, 97, 99)}}
    return out


def load(path: str) -> list[dict]:
    # docling writes warnings in between.
    lines = [x for x in Path(path).read_text("utf-8").split("\n") if x.startswith("{")]
    return [r for r in map(json.loads, lines) if "page" in r]


def main() -> None:
    pages = json.loads(Path(sys.argv[2]).read_text("utf-8"))
    self_test(pages)
    if sys.argv[1] == "self-test":
        return
    out = Path(sys.argv[4])
    seen = [{r["page"]: r["cells"] for r in load(path)} for path in sys.argv[3].split(",")]
    places = {p["page"]: Places(p, *(s[p["page"]] for s in seen)) for p in pages if p["page"] in seen[0]}
    print("words for the places, fewest:", min(p.words for p in places.values()),
          "| largest shift left, points:", round(max(p.worst for p in places.values()), 1))
    dpi = [1 / abs(p.matrix[0][0] / p.matrix[2][2]) for p in places.values()]
    print("size of the print on the scan against the PDF page:", round(min(dpi), 3), "to", round(max(dpi), 3))
    for path in sys.argv[5:]:
        run = {r["page"]: r["cells"] for r in load(path)}
        digits, extras, numbers = [], [], []
        for page in pages:
            if page["page"] in run:
                for total, part in zip((digits, extras, numbers), compare_page(page, run[page["page"]], places[page["page"]])):
                    total += part
        every, name = set(run), Path(path).stem
        result = {"run": name, "pages": len(every)}
        parts = {"40 pages": every, "without 16, 20, 26, 27": every - WEAK_PAGES, "only 16, 20, 26, 27": every & WEAK_PAGES}
        for template in ("letter", "table", "form", "small"):
            parts[template] = {p["page"] for p in pages if p["template"] == template} & every
        result["digits"] = {k: table(digits, extras, v) for k, v in parts.items() if v}
        result["values"] = {k: value_table(numbers, v) for k, v in list(parts.items())[:3] if v}
        result["by_page"] = {p: {k: v for k, v in table(digits, extras, {p})["all"].items() if k in ("digits", "wrong", "missing", "extra")}
                             for p in sorted(every)}
        result["read_as"] = Counter(f"{d[2]}->{d[4] or 'nothing'}" for d in digits if d[3] != "right").most_common(25)
        (out / f"{name}.count.json").write_text(json.dumps(result, ensure_ascii=False, indent=1), "utf-8")
        (out / f"{name}.errors.json").write_text(json.dumps(
            {"digits": [d for d in digits if d[3] != "right"], "extra": extras, "values": [n for n in numbers if not n[2]]},
            ensure_ascii=False), "utf-8")
        for part in ("40 pages", "without 16, 20, 26, 27"):
            for kind in ("all", "amounts", "box"):
                print(name, "|", part, "|", kind, "|", json.dumps(result["digits"].get(part, {}).get(kind)))
        print(name, "| values |", json.dumps(result["values"]["40 pages"]["amounts"]))


if __name__ == "__main__":
    main()
