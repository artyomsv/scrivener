"""The work of an OCR job (part 05, section 6). This part runs in "main" and parses no file.

A page with a usable text layer needs no OCR. Two parts are missing, so no program uses this work yet:
the pictures of the pages (artyomsv/scrivener#398) and the engine (artyomsv/scrivener#400).
"""

import hashlib
import json
from collections.abc import Callable, Mapping, Sequence
from contextlib import closing
from dataclasses import dataclass, field, replace
from pathlib import Path
from typing import Any

from docproc.contract import Contract
from docproc.job import JobFailed, Result, Send
from docproc.job import Worker as Work
from docproc.packet import Limits, Packet
from docproc.page_text import MAX_WORDS
from docproc.scan import MAX_MEMORY, PROGRAM
from docproc.worker_process import Worker, WorkerDied

MAX_PAGES = 40  # L30
# A page has at most 200,000 characters with max 6 bytes in JSON, and 50,000 words with max 70.
# In memory, a false answer can need 21 times as much.
MAX_PAGE_ANSWER = 8 * 1024 * 1024
TEXT_TIME = 30  # seconds (T) for the text layer of a page. The engine has the rest of L46


@dataclass(frozen=True)
class PageImage:
    """The picture of one page for the person. It waits as a file, so that the memory stays small."""

    file: Path
    type: str
    width: int
    height: int
    turned: int


@dataclass(frozen=True)
class PageText:
    """The text of one page in the form of the page set. "turned" is that of the picture too."""

    turned: int
    text: str = field(repr=False)
    words: list[list[float]] = field(repr=False)
    blocks: Sequence[Mapping[str, Any]] = field(repr=False)


@dataclass(frozen=True)
class Engine:
    """What reads the picture of a page. None: it could not read this one."""

    name: str
    version: str
    read: Callable[[Path, int, Sequence[str], Limits], PageText | None]


# Makes the picture of one page. The number is how far the page must be turned, or None when only the
# picture shows it.
type MakeImage = Callable[[Path, int, int | None, Limits], PageImage]


def ocr_with(contract: Contract, make_image: MakeImage, engine: Engine) -> Work:
    def ocr(packet: Packet, files: Mapping[int, Path], send: Send) -> Result:
        file, work = files[1], packet.work
        pages = _pages(work)
        layers = text_layers(
            file,
            [page for page in pages if page not in work["ocrPages"]],
            min(TEXT_TIME, packet.limits.page_timeout_seconds),
            contract,
        )
        rows: list[dict[str, Any]] = []
        images: list[PageImage] = []
        for number, page in enumerate(pages, 2):
            source, found = "TEXT_LAYER", layers.get(page)
            limits = packet.limits
            if page not in work["ocrPages"]:
                left = max(limits.page_timeout_seconds - TEXT_TIME, 1)
                limits = replace(limits, page_timeout_seconds=left)
            if found is None:
                source, found = "OCR", engine.read(file, page, work["languages"], limits)
            image = make_image(file, page, found.turned if found else None, limits)
            images.append(image)
            rows.append(_row(page, source, found, image))
            rows[-1]["image"] = _image_row(number, image)
        if all(row["source"] == "NONE" for row in rows):
            raise JobFailed("ocr_failed")
        named = {"name": engine.name, "version": engine.version}
        body = {
            "firstPage": pages[0],
            "lastPage": pages[-1],
            "engine": {**named, "languages": list(work["languages"])},
        }
        page_set = {"format": 1, **body, "pages": rows}
        # The words of each page are checked by "are_words_of".
        frame = {**page_set, "pages": [{**row, "words": []} for row in rows]}
        if contract.faults("page-set.schema.json#/$defs/fromSandbox", frame) or not all(
            are_words_of(row["words"], len(row["text"])) for row in rows
        ):
            raise JobFailed("internal_error")
        send("PAGE_TEXT", pages[0], _json(page_set))
        for page, image in zip(pages, images, strict=True):
            send("PAGE_IMAGE", page, image.file.read_bytes())
        return Result({"program": PROGRAM, "engine": named}, body)

    return ocr


def _json(value: object) -> bytes:
    return json.dumps(value, ensure_ascii=False, allow_nan=False).encode()


def _pages(work: Mapping[str, Any]) -> range:
    first, last = work["firstPage"], work["lastPage"]
    pages = range(first, last + 1)
    if not 1 <= len(pages) <= MAX_PAGES or not set(work["ocrPages"]) <= set(pages):
        raise JobFailed("packet_invalid")
    return pages


def _row(page: int, source: str, found: PageText | None, image: PageImage) -> dict[str, Any]:
    if found is None:
        empty: dict[str, Any] = {"text": "", "words": [], "blocks": []}
        return {"page": page, "source": "NONE", "turned": image.turned, **empty}
    return {
        "page": page,
        "source": source,
        "turned": found.turned,
        "text": found.text,
        "words": found.words,
        "blocks": found.blocks,
    }


def _image_row(number: int, image: PageImage) -> dict[str, Any]:
    content = image.file.read_bytes()
    return {
        "output": number,
        "type": image.type,
        "width": image.width,
        "height": image.height,
        "bytes": len(content),
        "sha256": hashlib.sha256(content).hexdigest(),
    }


def text_layers(
    file: Path, pages: Sequence[int], seconds: float, contract: Contract
) -> dict[int, PageText]:
    """The pages with a usable text layer. A page that ends its worker is not there."""
    found: dict[int, PageText] = {}
    waiting = list(pages)
    while waiting:
        words = file, MAX_MEMORY, *waiting
        worker = Worker(
            "docproc.page_worker",
            *words,
            max_bytes=MAX_PAGE_ANSWER * len(waiting),
            max_line=MAX_PAGE_ANSWER,
        )
        with closing(worker):
            try:
                while waiting:
                    line = worker.line(seconds)
                    if line is None:
                        raise WorkerDied
                    page = waiting.pop(0)
                    if text := _checked(line, page, contract):
                        found[page] = text
            except WorkerDied:
                waiting = waiting[1:]
    return found


def _checked(line: bytes, page: int, contract: Contract) -> PageText | None:
    """Nobody trusts a worker: a file can have taken it over."""
    try:
        value = json.loads(line, parse_constant=_refuse)
    except (ValueError, RecursionError) as error:
        raise JobFailed("internal_error") from error
    if value == {"page": page, "text": None}:
        return None
    if not isinstance(value, dict) or value.pop("page", None) != page:
        raise JobFailed("internal_error")
    if set(value) != {"turned", "text", "words", "blocks"} or any(
        contract.faults(f"page-set.schema.json#/$defs/page/properties/{name}", value[name])
        for name in ("turned", "text", "blocks")
    ):
        raise JobFailed("internal_error")
    if not are_words_of(value["words"], len(value["text"])) or not all(
        _is_block_of(block, len(value["text"])) for block in value["blocks"]
    ):
        raise JobFailed("internal_error")
    return PageText(**value)


def _refuse(number: str) -> object:
    raise ValueError(number)


def _is_block_of(block: Mapping[str, Any], length: int) -> bool:
    x0, y0, x1, y1 = block["box"]
    return bool(block["start"] + block["length"] <= length and x0 <= x1 and y0 <= y1)


def are_words_of(words: object, length: int) -> bool:
    """The rules of the schema, and that the words follow each other in the text.

    The schema needs 14 seconds for the 50,000 words of a full page.
    """
    end = 0
    if not isinstance(words, list) or len(words) > MAX_WORDS:
        return False
    for word in words:
        if not isinstance(word, list) or len(word) != 7:
            return False
        start, size, *box, confidence = word
        if any(type(one) is not int for one in (start, size, confidence)) or not (
            start >= end and size > 0 and 0 <= confidence <= 100
        ):
            return False
        if any(type(one) not in (int, float) or not 0 <= one <= 1 for one in box) or (
            box[0] > box[2] or box[1] > box[3]
        ):
            return False
        end = start + size
    return end <= length
