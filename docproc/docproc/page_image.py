"""The pictures of the pages for the person (part 05, section 6.3). This part parses no file."""

import base64
import io
import json
from contextlib import closing
from pathlib import Path
from typing import Any

from docproc import file_type
from docproc.file_type import JPEG, MAX_IMAGE_BYTES, PNG
from docproc.job import JobFailed
from docproc.ocr import PageImage
from docproc.packet import Limits
from docproc.scan import MAX_MEMORY, START_TIME
from docproc.worker_process import Worker, WorkerDied

# Base64 needs 4 signs for 3 bytes. The rest of the line is short.
MAX_ANSWER = MAX_IMAGE_BYTES * 4 // 3 + 1000
_NAMES = {"type", "width", "height", "turned", "unsure", "content"}


def make_page_image(file: Path, page: int, turned: int | None, limits: Limits) -> PageImage | None:
    """None: nobody can draw this page. The picture waits beside the file."""
    sizes = limits.max_page_pixels, limits.image_side, MAX_MEMORY
    words = file, page, -1 if turned is None else turned, *sizes
    with closing(Worker("docproc.image_worker", *words, max_bytes=MAX_ANSWER)) as worker:
        try:
            worker.wait_until_ready(START_TIME)
        except WorkerDied as error:
            raise JobFailed("internal_error") from error
        try:
            line = worker.line(limits.page_timeout_seconds)
        except WorkerDied:
            return None
    if line is None:
        return None
    return _checked(line, turned, limits.image_side, file.with_name(f"image-{page}"))


def _checked(line: bytes, turned: int | None, side: int, target: Path) -> PageImage | None:
    """Nobody trusts a worker: a file can have taken it over."""
    try:
        value = json.loads(line)
    except (ValueError, RecursionError) as error:
        raise JobFailed("internal_error") from error
    if value == {"fault": "file_damaged"}:
        return None
    if value == {"fault": "page_too_large"}:
        raise JobFailed("page_too_large")
    if not isinstance(value, dict) or set(value) != _NAMES:
        raise JobFailed("internal_error")
    if type(value["unsure"]) is not bool:
        raise JobFailed("internal_error")
    if type(value["turned"]) is not int or value["turned"] not in (
        (0, 90, 180, 270) if turned is None else (turned,)
    ):
        raise JobFailed("internal_error")
    target.write_bytes(_content(value, side))
    return PageImage(
        target, value["type"], value["width"], value["height"], value["turned"], value["unsure"]
    )


def _content(value: dict[str, Any], max_side: int) -> bytes:
    kind, size = value["type"], (value["width"], value["height"])
    if kind not in (JPEG, PNG) or not isinstance(value["content"], str):
        raise JobFailed("internal_error")
    if not all(type(side) is int and 0 < side <= max_side for side in size):
        raise JobFailed("internal_error")
    try:
        content = base64.b64decode(value["content"], validate=True)
        real = file_type.size_of_picture(io.BytesIO(content), kind)
    except (ValueError, file_type.Damaged) as error:
        raise JobFailed("internal_error") from error
    if (
        real != size
        or len(content) > MAX_IMAGE_BYTES
        or not file_type.has_only_pixels(io.BytesIO(content), kind)
    ):
        raise JobFailed("internal_error")
    return content
