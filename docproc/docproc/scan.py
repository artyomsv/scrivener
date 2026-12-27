"""The work of a SCAN job (part 05, section 5). This part runs in "main" and parses no file."""

import json
import time
from collections.abc import Callable, Mapping
from contextlib import closing
from dataclasses import dataclass
from pathlib import Path
from typing import Any, TypeGuard

from docproc.file_type import JPEG, MAX_SIDE_OF_PDF, PDF, PNG
from docproc.job import JobFailed, Result, Send
from docproc.job import Worker as Work
from docproc.packet import Packet
from docproc.worker_process import Worker, WorkerDied, lines

PROGRAM = {"name": "docproc", "version": "1"}

# Seconds (T). A hostile file ends in less than 60 (T-SBX-07).
START_TIME = 20  # until the worker is ready
LOOK_TIME = 20  # until the type, the pages and their sizes are known
PAGE_TIME = 10  # for the text layer of one page
ALL_TIME = 50
MAX_MEMORY = 2 * 1024**3
MAX_ANSWER = 64 * 1024

_FAULTS = (
    "file_type_refused",
    "file_has_password",
    "file_damaged",
    "too_many_pages",
    "page_too_large",
)


@dataclass(frozen=True)
class Clean:
    """What the virus scan found out about a clean file. Without it there is no result."""

    engine: Mapping[str, str]
    signatures_at: str


# Raises JobFailed, or says that the file is clean.
type VirusScan = Callable[[Packet, Path], Clean]


def no_virus_scan(packet: Packet, file: Path) -> Clean:
    """The place of ClamAV: artyomsv/scrivener#376. Until then no file counts as clean."""
    del packet, file
    raise JobFailed("internal_error")


def scan_with(virus_scan: VirusScan) -> Work:
    def scan(packet: Packet, files: Mapping[int, Path], send: Send) -> Result:
        del send
        clean = virus_scan(packet, files[1])
        found = look_at(files[1], packet.work["maxPages"], packet.limits.max_page_pixels)
        return Result(
            {"program": PROGRAM, "engine": clean.engine},
            {**found, "signaturesAt": clean.signatures_at},
        )

    return scan


def look_at(file: Path, max_pages: int, max_pixels: int) -> dict[str, Any]:
    """Type, pages and text layers. JobFailed has the code of a file that cannot be imported."""
    end = time.monotonic() + ALL_TIME
    first = _File(max_pages, max_pixels)
    limits = max_pages, max_pixels, MAX_MEMORY
    while first.next_page is not None and time.monotonic() < end:
        words = file, first.next_page, *limits
        worker = Worker("docproc.scan_worker", *words, max_bytes=MAX_ANSWER)
        with closing(worker):
            try:
                worker.wait_until_ready(min(START_TIME, end - time.monotonic()))
            except WorkerDied:
                first.did_not_start()
                continue
            try:
                for number, line in enumerate(lines(worker, LOOK_TIME, PAGE_TIME, end)):
                    first.take(line, is_file=number == 0)
                first.end()
            except WorkerDied:
                first.died()
    return first.body()


class _File:
    """What the workers said. Nobody trusts them: a file can have taken one over."""

    def __init__(self, max_pages: int, max_pixels: int) -> None:
        self.next_page: int | None = 1
        self._max_pages = max_pages
        self._max_pixels = max_pixels
        self._said: dict[str, Any] = {}
        self._type = ""
        self._sizes: list[tuple[float, float]] = []
        self._layers: list[bool] = []

    def take(self, line: bytes, is_file: bool) -> None:
        value = _object(line)
        if not is_file:
            self._take_page(value)
        elif self._said:
            # The same file, so another worker must say the same.
            if value != self._said:
                raise JobFailed("internal_error")
        elif set(value) == {"fault"} and value["fault"] in _FAULTS:
            raise JobFailed(value["fault"])
        else:
            self._take_file(value)
            self._said = value

    def _take_file(self, value: dict[str, Any]) -> None:
        kind, sizes = value.get("mediaType"), value.get("pages")
        if set(value) != {"mediaType", "pages"} or not isinstance(sizes, list):
            raise JobFailed("internal_error")
        if kind not in (PDF, JPEG, PNG):
            raise JobFailed("internal_error")
        if not 1 <= len(sizes) <= (self._max_pages if kind == PDF else 1):
            raise JobFailed("internal_error")
        if not all(
            isinstance(one, list) and len(one) == 2 and self._is_size(kind, *one) for one in sizes
        ):
            raise JobFailed("internal_error")
        self._type = kind
        self._sizes = [(width, height) for width, height in sizes]
        self._layers = [False] * len(sizes)

    def _is_size(self, kind: str, width: object, height: object) -> bool:
        """The limits of the worker again. It can have been taken over."""
        if kind == PDF:
            return (
                _is_number(width) and _is_number(height) and max(width, height) <= MAX_SIDE_OF_PDF
            )
        if type(width) is not int or type(height) is not int:
            return False
        return min(width, height) > 0 and width * height <= self._max_pixels

    def _take_page(self, value: dict[str, Any]) -> None:
        page, layer = value.get("page"), value.get("textLayer")
        # 1.0 and true are equal to 1.
        if set(value) != {"page", "textLayer"} or type(page) is not int or page != self.next_page:
            raise JobFailed("internal_error")
        if self._type != PDF or not isinstance(layer, bool):
            raise JobFailed("internal_error")
        self._layers[page - 1] = layer
        self._go_on()

    def _go_on(self) -> None:
        assert self.next_page is not None
        self.next_page = self.next_page + 1 if self.next_page < len(self._sizes) else None

    def end(self) -> None:
        """The worker ended well, so it must have said all."""
        if not self._sizes or (self._type == PDF and self.next_page is not None):
            raise JobFailed("internal_error")
        self.next_page = None

    def did_not_start(self) -> None:
        """Our fault. When the pages are known, this one goes to OCR."""
        if not self._sizes:
            raise JobFailed("internal_error")
        self.died()

    def died(self) -> None:
        """Without the first line, the file itself is the fault. Else only this one page is."""
        if not self._sizes:
            raise JobFailed("file_damaged")
        if self.next_page is not None:
            self._go_on()

    def body(self) -> dict[str, Any]:
        """A page that nobody could read or had time for goes to OCR."""
        if not self._sizes:
            raise JobFailed("file_damaged")
        return {
            "mediaType": self._type,
            "pageCount": len(self._sizes),
            "pages": [
                {"page": at, "textLayer": layer, "width": size[0], "height": size[1]}
                for at, (size, layer) in enumerate(zip(self._sizes, self._layers, strict=True), 1)
            ],
            # STATEMENT_IMPORT is a later step. Until then nobody looks for a bank statement.
            "statementFound": False,
        }


def _object(line: bytes) -> dict[str, Any]:
    try:
        value = json.loads(line)
    except (ValueError, RecursionError) as error:
        raise JobFailed("internal_error") from error
    if not isinstance(value, dict):
        raise JobFailed("internal_error")
    return value


def _is_number(value: object) -> TypeGuard[float]:
    return type(value) in (int, float) and value > 0  # type: ignore[operator]
