"""T-DOC-17: the OCR job. A page with a usable text layer skips OCR."""

import json
from collections.abc import Mapping, Sequence
from contextlib import closing
from pathlib import Path
from typing import Any

import pytest

from docproc import crypto, ocr
from docproc.channel import Channel
from docproc.contract import Contract
from docproc.job import Job, JobFailed
from docproc.ocr import Engine, PageImage, PageText, are_words_of, ocr_with, text_layers
from docproc.packet import Limits
from docproc.program import WORKERS
from docproc.scan import MAX_MEMORY
from docproc.worker_process import Worker
from tests.fake_gateway import FakeGateway, Service
from tests.pdfs import OWN, form, text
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
from tests.test_scan import endless, three_pages

LETTER = (ROOT / "testdata" / "made" / "TEST-letter.pdf").read_bytes()
GOOD_WORDS = [[0, 4, 0.1, 0.1, 0.2, 0.2, 99], [5, 2, 0, 0, 1, 1, 0]]


class Parts:
    """Stands for the pictures and the engine, and remembers what they were asked."""

    def __init__(self, folder: Path, reads: bool = True) -> None:
        self.folder = folder
        self.reads = reads
        self.asked: list[int] = []
        self.turns: list[int | None] = []

    def image(self, file: Path, page: int, turned: int | None, limits: Limits) -> PageImage:
        del file, limits
        self.turns.append(turned)
        path = self.folder / f"TEST-image-{page}"
        path.write_bytes(b"TEST-image %d" % page)
        return PageImage(path, "image/png", 1, 1, 270 if turned is None else turned)

    def read(
        self, file: Path, page: int, languages: Sequence[str], limits: Limits
    ) -> PageText | None:
        del file, limits
        assert list(languages) == ["deu", "eng"]
        self.asked.append(page)
        return PageText(90, "TEST", [[0, 4, 0, 0, 1, 1, 50]], []) if self.reads else None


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
    doubt = text(50, 700, "TEST line with more than fifty characters, so that it counts")
    doubt += b"".join(text(50 + 14 * at, 600, sign) for at, sign in enumerate("1234.50"))
    file = three_pages(doubt, {})
    # The second page has no font of its own in this file, so it gets the one of the others.
    file = file.replace(b"/Resources << /XObject", b"/Resources << /Font << /F 3 0 R >> /XObject")
    work = {"firstPage": 2, "lastPage": 2, "ocrPages": []}

    service = job(file, work, parts, unit, tmp_path)

    assert (end_of(service), parts.asked) == ("ok", [2])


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

    assert list(text_layers(path, [1, 2, 3], 3, contract)) == [1, 3]


def test_a_page_that_is_not_in_the_file_has_no_text(contract: Contract, tmp_path: Path) -> None:
    path = tmp_path / "TEST-file"
    path.write_bytes(three_pages(b"", {OWN: form(b"0 0 9 9 re f", 6)}))

    with closing(Worker("docproc.page_worker", path, MAX_MEMORY, 4, 1, max_bytes=10**6)) as worker:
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
