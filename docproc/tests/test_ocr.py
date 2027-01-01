"""T-DOC-17: the OCR job. A page with a usable text layer skips OCR."""

import io
import json
import os
import time
from collections.abc import Mapping, Sequence
from contextlib import closing
from pathlib import Path
from typing import Any

import pytest
from pypdfium2 import PdfDocument

from docproc import crypto, file_type, layout, ocr
from docproc.channel import Channel
from docproc.contract import Contract
from docproc.job import Job, JobFailed
from docproc.ocr import Engine, PageImage, PageText, are_words_of, ocr_with, text_layers
from docproc.packet import Limits
from docproc.page_image import make_page_image
from docproc.page_text import MAX_BLOCKS
from docproc.pdf_page import read_page
from docproc.program import WORKERS
from docproc.scan import MAX_MEMORY
from docproc.worker_process import Worker
from tests.fake_gateway import FakeGateway, Service
from tests.pdfs import OWN, form, pdf, text
from tests.samples import (
    JOB_ID,
    OUTPUT_KEY,
    ROOT,
    SCHEMAS,
    VAULT_ID,
    Certificate,
    locked_file,
    open_stream,
    packet,
    unwrap,
)
from tests.test_job import end_of, result_of
from tests.test_page_image import SCANS, scan
from tests.test_scan import LINE, endless, three_pages

LETTER = (ROOT / "testdata" / "made" / "TEST-letter.pdf").read_bytes()
GOOD_WORDS = [[0, 4, 0.1, 0.1, 0.2, 0.2, 99], [5, 2, 0, 0, 1, 1, 0]]
GOOD_BLOCK = {"kind": "TEXT", "start": 0, "length": 4, "box": [0, 0, 1, 1]}


class Parts:
    """Stands for the pictures and the engine, and remembers what they were asked."""

    def __init__(self, folder: Path, reads: bool = True) -> None:
        self.folder = folder
        self.reads = reads
        self.asked: list[int] = []
        self.turns: list[int | None] = []
        self.blocks: list[dict[str, Any]] = [GOOD_BLOCK]
        self.text = "TEST"
        self.turned_by_image: int | None = None
        self.seconds_to_read = 0.0
        self.not_drawn: list[int] = []
        self.unsure: list[int] = []
        # What each part may use: its name, the page and the seconds.
        self.limits: list[tuple[str, int, int]] = []

    def image(self, file: Path, page: int, turned: int | None, limits: Limits) -> PageImage | None:
        del file
        self.limits.append(("image", page, limits.page_timeout_seconds))
        self.turns.append(turned)
        if page in self.not_drawn:
            return None
        path = self.folder / f"TEST-image-{page}"
        path.write_bytes(b"TEST-image %d" % page)
        seen = self.turned_by_image
        if seen is None:
            seen = 270 if turned is None else turned
        return PageImage(path, "image/png", 1, 1, seen, page in self.unsure)

    def read(
        self, file: Path, page: int, languages: Sequence[str], limits: Limits
    ) -> PageText | None:
        del file
        self.limits.append(("engine", page, limits.page_timeout_seconds))
        time.sleep(self.seconds_to_read)
        assert list(languages) == ["deu", "eng"]
        self.asked.append(page)
        words: list[list[float]] = [[0, 4, 0, 0, 1, 1, 50]]
        return PageText(90, self.text, words, self.blocks) if self.reads else None


@pytest.fixture
def parts(tmp_path_factory: pytest.TempPathFactory) -> Parts:
    return Parts(tmp_path_factory.mktemp("TEST-images"))


def job(
    file: bytes, work: Mapping[str, Any], parts: Parts, unit: Certificate, folder: Path
) -> Service:
    contract = Contract(SCHEMAS)
    given = packet(file=file)
    given["work"] |= work
    service = Service(given, {1: locked_file(file)})
    worker = ocr_with(contract, parts.image, Engine("TEST-engine", "0", parts.read))
    with FakeGateway(unit.file, unit.key, service) as gateway:
        channel = Channel(gateway.url, unit.pem, lambda seconds: None)
        Job(channel, contract, folder, {"OCR": worker}).run()
    return service


def output(service: Service, number: int) -> bytes:
    row = result_of(service)["outputs"][number - 1]
    context = crypto.ResultContext(VAULT_ID, JOB_ID, 1, "OCR", number)
    return unwrap(open_stream(OUTPUT_KEY, service.outputs[number], context), row["sizeBytes"])


@pytest.mark.covers("FR-22")
def test_a_page_with_a_text_layer_skips_ocr(
    parts: Parts, unit: Certificate, contract: Contract, tmp_path: Path
) -> None:
    service = job(LETTER, {"firstPage": 1, "lastPage": 2, "ocrPages": []}, parts, unit, tmp_path)

    assert end_of(service) == "ok"
    assert (parts.asked, parts.turns) == ([], [0, 0])
    result = result_of(service)
    assert [(one["kind"], one["page"]) for one in result["outputs"]] == [
        ("PAGE_TEXT", 1),
        ("PAGE_IMAGE", 1),
        ("PAGE_IMAGE", 2),
    ]
    page_set = json.loads(output(service, 1))
    assert contract.faults("page-set.schema.json#/$defs/fromSandbox", page_set) == set()
    assert [page["source"] for page in page_set["pages"]] == ["TEXT_LAYER"] * 2
    first = page_set["pages"][0]
    assert "TEST PAPER, NOT A REAL DOCUMENT" in " ".join(first["text"].split())
    start, length, *_ = first["words"][0]
    assert first["text"][start : start + length] == first["text"].split()[0]
    second = " ".join(page_set["pages"][1]["text"].split())
    assert "Diese Seite gehört zum selben Brief." in second
    assert "CHF 0.00 und CHF 0.01." in second
    assert (first["image"]["output"], output(service, 3)) == (2, b"TEST-image 2")


def test_other_pages_go_to_the_engine(parts: Parts, unit: Certificate, tmp_path: Path) -> None:
    work = {"firstPage": 1, "lastPage": 2, "ocrPages": [2]}
    service = job(LETTER, work, parts, unit, tmp_path)

    pages = json.loads(output(service, 1))["pages"]
    assert [page["source"] for page in pages] == ["TEXT_LAYER", "OCR"]
    assert (parts.asked, parts.turns, pages[1]["turned"]) == ([2], [0, 90], 90)


def test_a_page_in_doubt_goes_to_the_engine(
    parts: Parts, unit: Certificate, tmp_path: Path
) -> None:
    """The list of the packet is only what SCAN found. The page decides."""
    doubt = text(50, 700, LINE)
    doubt += b"".join(text(50 + 14 * at, 600, sign) for at, sign in enumerate("1234.50"))
    file = pdf(doubt)
    assert read_page(PdfDocument(file), 0).doubt == "a number in parts"
    work = {"firstPage": 1, "lastPage": 1, "ocrPages": []}

    service = job(file, work, parts, unit, tmp_path)

    assert (end_of(service), parts.asked) == ("ok", [1])


def test_a_page_with_too_many_blocks_is_in_doubt(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(layout, "MAX_BLOCKS", 4)

    assert read_page(PdfDocument(LETTER), 1).doubt == "too many blocks"


def test_a_page_that_nobody_can_draw_has_no_text(
    parts: Parts, unit: Certificate, contract: Contract, tmp_path: Path
) -> None:
    """Nobody could compare the text with its page."""
    parts.not_drawn = [1]
    service = job(LETTER, {"firstPage": 1, "lastPage": 2, "ocrPages": []}, parts, unit, tmp_path)

    page_set = json.loads(output(service, 1))
    assert contract.faults("page-set.schema.json#/$defs/fromSandbox", page_set) == set()
    marks = [
        [one[name] for name in ("source", "turned", "drawn", "unsure")] for one in page_set["pages"]
    ]
    assert marks == [["NONE", 0, False, True], ["TEXT_LAYER", 0, True, False]]
    white = output(service, 2)
    assert file_type.size_of_picture(io.BytesIO(white), file_type.PNG) == (1, 1)
    assert file_type.has_only_pixels(io.BytesIO(white), file_type.PNG)


@pytest.mark.covers("FR-22")
def test_a_job_with_real_pictures(parts: Parts, unit: Certificate, tmp_path: Path) -> None:
    contract = Contract(SCHEMAS)
    given = packet(file=LETTER)
    given["work"] |= {"firstPage": 1, "lastPage": 2, "ocrPages": [2]}
    service = Service(given, {1: locked_file(LETTER)})
    work = ocr_with(contract, make_page_image, Engine("TEST-engine", "0", parts.read))
    with FakeGateway(unit.file, unit.key, service) as gateway:
        channel = Channel(gateway.url, unit.pem, lambda seconds: None)
        Job(channel, contract, tmp_path, {"OCR": work}).run()

    pages = json.loads(output(service, 1))["pages"]
    assert [(one["turned"], one["image"]["width"]) for one in pages] == [(0, 1_414), (90, 2_000)]
    assert output(service, 3).startswith(b"\x89PNG")


@pytest.mark.covers("FR-22")
@pytest.mark.parametrize(("ocr_pages", "source"), [([], "TEXT_LAYER"), ([1], "OCR")])
def test_the_mark_of_an_unsure_page_is_in_the_page_set(
    parts: Parts, unit: Certificate, tmp_path: Path, ocr_pages: list[int], source: str
) -> None:
    """Also when the text layer says that it is sure. The other page has no mark."""
    parts.unsure = [1]
    work = {"firstPage": 1, "lastPage": 2, "ocrPages": ocr_pages}
    service = job(LETTER, work, parts, unit, tmp_path)

    first, second = json.loads(output(service, 1))["pages"]
    assert (first["source"], first["drawn"], first["unsure"]) == (source, True, True)
    assert first["text"]
    assert second["unsure"] is False


@pytest.mark.covers("FR-22")
def test_a_letter_with_a_broken_logo_is_read_and_unsure(
    parts: Parts, unit: Certificate, contract: Contract, tmp_path: Path
) -> None:
    """The whole way with the real worker. Before, this job ended with "ocr_failed"."""

    def page_of(logo: bytes, name: str) -> dict[str, Any]:
        letter = pdf(
            text(50, 600, LINE) + b"q 100 0 0 50 50 750 cm /X10 Do Q", "", {10: logo}, (10,)
        )
        given = packet(file=letter)
        given["work"] |= {"firstPage": 1, "lastPage": 1, "ocrPages": []}
        service = Service(given, {1: locked_file(letter)})
        work = ocr_with(contract, make_page_image, Engine("TEST-engine", "0", parts.read))
        with FakeGateway(unit.file, unit.key, service) as gateway:
            channel = Channel(gateway.url, unit.pem, lambda seconds: None)
            Job(channel, contract, _folder(tmp_path, name), {"OCR": work}).run()
        assert end_of(service) == "ok"
        page_set = json.loads(output(service, 1))
        assert contract.faults("page-set.schema.json#/$defs/fromSandbox", page_set) == set()
        page: dict[str, Any] = page_set["pages"][0]
        return page

    logo = SCANS["DCTDecode"]
    good = page_of(scan("DCTDecode", logo), "good")
    broken = page_of(scan("DCTDecode", logo[:200]), "broken")

    assert (good["drawn"], good["unsure"]) == (True, False)
    assert (broken["drawn"], broken["unsure"]) == (True, True)
    assert broken["source"] == "TEXT_LAYER"
    assert broken["text"] == good["text"] != ""


def test_picture_and_text_must_have_the_same_turn(
    parts: Parts, unit: Certificate, tmp_path: Path
) -> None:
    parts.turned_by_image = 180

    service = job(LETTER, {"firstPage": 1, "lastPage": 1, "ocrPages": []}, parts, unit, tmp_path)
    assert end_of(service) == "internal_error"


@pytest.mark.parametrize(
    "blocks",
    [
        [GOOD_BLOCK | {"start": 1}],
        [GOOD_BLOCK | {"box": [1, 0, 0, 1]}],
        [GOOD_BLOCK | {"box": [0, 1, 1, 0]}],
        [GOOD_BLOCK | {"kind": "TEST"}],
        [GOOD_BLOCK] * (MAX_BLOCKS + 1),
    ],
)
def test_nobody_trusts_the_blocks_of_the_engine(
    parts: Parts, unit: Certificate, tmp_path: Path, blocks: list[dict[str, Any]]
) -> None:
    parts.blocks = blocks

    service = job(LETTER, {"firstPage": 1, "lastPage": 1, "ocrPages": [1]}, parts, unit, tmp_path)
    assert end_of(service) == "internal_error"


def test_all_steps_of_a_page_share_its_time(
    parts: Parts, unit: Certificate, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(ocr, "TEXT_TIME", 3)
    parts.seconds_to_read = 2
    file = three_pages(b"/X10 Do", endless())

    job(file, {"firstPage": 1, "lastPage": 3, "ocrPages": [3]}, parts, unit, tmp_path)

    limits = {(name, page): seconds for name, page, seconds in parts.limits}
    all_time = packet()["limits"]["pageTimeoutSeconds"]
    assert limits["engine", 3] == all_time
    assert limits["image", 1] >= all_time - 3
    # The text layer of the second page took 3 seconds, and then the engine took 2.
    assert all_time - 10 < limits["engine", 2] <= all_time - 3
    assert limits["image", 2] <= limits["engine", 2] - 2


def test_no_text_of_a_page_is_in_the_log(
    parts: Parts,
    unit: Certificate,
    tmp_path: Path,
    capfd: pytest.CaptureFixture[str],
    caplog: pytest.LogCaptureFixture,
) -> None:
    """Also not when the job ends with a fault. The control shows that the search finds something."""
    file = pdf(text(50, 700, f"CANARY-layer {LINE}"))
    parts.text = "CANARY-engine"
    work = {"firstPage": 1, "lastPage": 1}
    good = job(file, {**work, "ocrPages": []}, parts, unit, _folder(tmp_path, "1"))
    engine = job(file, {**work, "ocrPages": [1]}, parts, unit, _folder(tmp_path, "2"))
    parts.blocks = [GOOD_BLOCK | {"start": 99}]
    bad = job(file, {**work, "ocrPages": [1]}, parts, unit, _folder(tmp_path, "3"))

    assert "CANARY-layer" in output(good, 1).decode()
    assert "CANARY-engine" in output(engine, 1).decode()
    assert end_of(bad) == "internal_error"
    log = "".join(capfd.readouterr()) + caplog.text
    assert "CANARY-" not in log
    os.write(1, b"CANARY-control")
    assert "CANARY-" in capfd.readouterr().out


def _folder(parent: Path, name: str) -> Path:
    folder = parent / f"TEST-{name}"
    folder.mkdir()
    return folder


@pytest.mark.parametrize("languages", [[], ["eng"], [""]])
def test_the_language_is_never_empty(
    parts: Parts, unit: Certificate, tmp_path: Path, languages: list[str]
) -> None:
    work = {"firstPage": 1, "lastPage": 1, "ocrPages": [1], "languages": languages}

    assert end_of(job(LETTER, work, parts, unit, tmp_path)) == "packet_invalid"
    assert parts.asked == []


def test_a_text_worker_that_does_not_start_is_our_fault(
    parts: Parts, unit: Certificate, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(ocr, "MAX_MEMORY", "TEST")  # no number, so the worker ends with a fault

    service = job(LETTER, {"firstPage": 1, "lastPage": 1, "ocrPages": []}, parts, unit, tmp_path)
    assert (end_of(service), parts.asked) == ("internal_error", [])


def test_a_job_without_a_readable_page_fails(
    unit: Certificate, tmp_path: Path, tmp_path_factory: pytest.TempPathFactory
) -> None:
    parts = Parts(tmp_path_factory.mktemp("TEST-images"), reads=False)

    service = job(
        LETTER, {"firstPage": 1, "lastPage": 2, "ocrPages": [1, 2]}, parts, unit, tmp_path
    )
    assert end_of(service) == "ocr_failed"


def test_one_bad_page_does_not_stop_the_job(
    unit: Certificate, tmp_path: Path, tmp_path_factory: pytest.TempPathFactory
) -> None:
    parts = Parts(tmp_path_factory.mktemp("TEST-images"), reads=False)

    service = job(LETTER, {"firstPage": 1, "lastPage": 2, "ocrPages": [1]}, parts, unit, tmp_path)
    pages = json.loads(output(service, 1))["pages"]
    assert [page["source"] for page in pages] == ["NONE", "TEXT_LAYER"]
    # Only the picture knows its turn.
    assert (pages[0]["text"], pages[0]["turned"], parts.turns) == ("", 270, [None, 0])
    # A person can see this page. Only its text is missing.
    assert [page["drawn"] for page in pages] == [True, True]


@pytest.mark.parametrize(
    "work",
    [
        {"firstPage": 2, "lastPage": 1, "ocrPages": []},
        {"firstPage": 1, "lastPage": 41, "ocrPages": []},
        {"firstPage": 1, "lastPage": 2, "ocrPages": [3]},
    ],
)
def test_wrong_pages_are_refused(
    parts: Parts, unit: Certificate, tmp_path: Path, work: dict[str, Any]
) -> None:
    assert end_of(job(LETTER, work, parts, unit, tmp_path)) == "packet_invalid"


@pytest.mark.covers("NFR-24")
def test_an_endless_page_costs_only_itself(contract: Contract, tmp_path: Path) -> None:
    path = tmp_path / "TEST-file"
    path.write_bytes(three_pages(b"/X10 Do", endless()))

    assert list(text_layers(path, [1, 2, 3], 3, contract, {})) == [1, 3]


def test_a_page_that_is_not_in_the_file_has_no_text(contract: Contract, tmp_path: Path) -> None:
    path = tmp_path / "TEST-file"
    path.write_bytes(three_pages(b"", {OWN: form(b"0 0 9 9 re f", 6)}))

    with closing(Worker("docproc.page_worker", path, MAX_MEMORY, 4, 1, max_bytes=10**6)) as worker:
        worker.wait_until_ready(20)
        assert worker.line(20) == b'{"page": 4, "text": null}'
        assert ocr._checked(worker.line(20) or b"", 1, contract)


@pytest.mark.parametrize(
    "answer",
    [
        b"TEST",
        b"[]",
        b"{}",
        b'{"page": 2, "text": null}',
        b'{"page": 1, "text": "", "words": [], "blocks": []}',
        b'{"page": 1, "turned": 45, "text": "", "words": [], "blocks": []}',
        b'{"page": 1, "turned": 0, "text": "\\u0000", "words": [], "blocks": []}',
        b'{"page": 1, "turned": 0, "text": "", "words": [[0, 1, 0, 0, 1, 1, 9]], "blocks": []}',
        b'{"page": 1, "turned": 0, "text": "", "words": [], "blocks": [{"kind": "TEXT", "start": 0,'
        b' "length": 1, "box": [0, 0, 1, 1]}]}',
        b'{"page": 1, "turned": 0, "text": "", "words": [], "blocks": [{"kind": "TEXT", "start": 0,'
        b' "length": 0, "box": [NaN, 0, 1, 1]}]}',
        b'{"page": 1, "turned": 0, "text": "", "words": [], "blocks": [{"kind": "TEXT", "start": 0,'
        b' "length": 0, "box": [1, 0, 0, 1]}]}',
    ],
)
def test_nobody_trusts_the_answer_of_a_worker(answer: bytes, contract: Contract) -> None:
    with pytest.raises(JobFailed):
        ocr._checked(answer, 1, contract)


def test_the_worker_of_a_text_layer_is_sure_and_has_a_limit_of_blocks(contract: Contract) -> None:
    def answer(confidence: int, blocks: int) -> bytes:
        words = [[0, 4, 0, 0, 1, 1, confidence]]
        row = {"page": 1, "turned": 0, "text": "TEST", "words": words}
        return json.dumps({**row, "blocks": [GOOD_BLOCK] * blocks}).encode()

    assert ocr._checked(answer(100, MAX_BLOCKS), 1, contract)
    for bad in (answer(99, 1), answer(100, MAX_BLOCKS + 1)):
        with pytest.raises(JobFailed):
            ocr._checked(bad, 1, contract)


@pytest.mark.parametrize(
    "words",
    [
        None,
        [None],
        [[0, 1, 0, 0, 1, 1]],
        [[0, 0, 0, 0, 1, 1, 9]],
        [[-1, 1, 0, 0, 1, 1, 9]],
        [[0.5, 1, 0, 0, 1, 1, 9]],
        [[True, 1, 0, 0, 1, 1, 9]],
        [[0, 1, 0, 0, 1, 1.1, 9]],
        [[0, 1, 0, 0, 1, "1", 9]],
        [[0, 1, 0, 0, 1, float("nan"), 9]],
        [[0, 1, 0, 0, 1, 1, 101]],
        [[0, 1, 1, 0, 0, 1, 9]],
        [[0, 1, 0, 1, 1, 0, 9]],
        [[4, 1, 0, 0, 1, 1, 9], [0, 1, 0, 0, 1, 1, 9]],
        [[6, 2, 0, 0, 1, 1, 9]],
        [[0, 1, 0, 0, 1, 1, 9]] * 50_001,
    ],
)
def test_a_wrong_word_is_refused(words: object) -> None:
    assert are_words_of(GOOD_WORDS, 7)
    assert not are_words_of(words, 7)


def test_no_program_has_the_job_before_all_its_parts() -> None:
    assert set(WORKERS) == {"SCAN"}
