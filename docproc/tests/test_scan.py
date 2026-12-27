"""T-SBX-07, T-UPL-04: hostile files end in time with their code, and "main" always goes on."""

import json
import random
import signal
import subprocess
import sys
import time
import zlib
from collections.abc import Callable
from contextlib import closing
from pathlib import Path
from typing import Any

import pytest

from docproc import scan
from docproc.channel import Channel
from docproc.contract import Contract
from docproc.job import Job, JobFailed
from docproc.packet import Packet
from docproc.scan import Clean, look_at, scan_with
from docproc.virus_scan import ClamScan
from docproc.worker_process import Worker, WorkerDied, lines
from tests.fake_gateway import FakeGateway, Service
from tests.pdfs import (
    OWN,
    file,
    form,
    pages,
    stream,
    text,
    with_locked_attachments,
    with_packed_objects,
    with_password,
)
from tests.pictures import jpeg, png, size_part
from tests.samples import MEASURED, ROOT, Certificate, locked_file, packet
from tests.test_job import end_of, result_of

MAX_PAGES = 200  # L12
MAX_PIXELS = 100_000_000  # L47
LINE = "TEST line with more than fifty characters, so that it counts"
SIDE = 14_173.2283  # points: 5,000 mm


@pytest.fixture
def look(tmp_path: Path) -> Callable[..., dict[str, Any]]:
    def at(content: bytes, name: str = "") -> dict[str, Any]:
        path = tmp_path / "TEST-file"
        path.write_bytes(content)
        begin = time.monotonic()
        try:
            return look_at(path, MAX_PAGES, MAX_PIXELS)
        finally:
            seconds = time.monotonic() - begin
            assert seconds < 60
            if name:
                MEASURED.append(f"scan of {name}, {len(content)} bytes: {seconds:.2f} s")

    return at


def endless() -> dict[int, bytes]:
    """10 forms in each of 10 forms, and so on. The number of the first is OWN."""
    last = OWN + 14
    forms = {at: form(f"/X{at + 1} Do ".encode() * 10, at + 1) for at in range(OWN, last)}
    return {**forms, last: form(b"0 0 9 9 re f", 6)}


def three_pages(second: bytes, more: dict[int, bytes]) -> bytes:
    """Good text on the first and the last page. The second one draws the object OWN."""
    good = stream(text(50, 700, LINE))
    font = "/Resources << /Font << /F 3 0 R >> >>"
    page = "<< /Type /Page /Parent 2 0 R /Contents {} 0 R {} >>"
    return file(
        {
            1: b"<< /Type /Catalog /Pages 2 0 R >>",
            2: b"<< /Type /Pages /Count 3 /Kids [40 0 R 41 0 R 40 0 R] /MediaBox [0 0 595 842] >>",
            3: b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
            6: stream(b"0 0 9 9 re f", "/Type /XObject /Subtype /Form /BBox [0 0 9 9]"),
            40: page.format(42, font).encode(),
            41: page.format(43, f"/Resources << /XObject << /X{OWN} {OWN} 0 R >> >>").encode(),
            42: good,
            43: stream(second),
            **more,
        }
    )


# --- Good files


def test_a_pdf_with_text_and_without(look: Any) -> None:
    found = look(three_pages(b"/X10 Do", {OWN: form(b"0 0 9 9 re f", 6)}), "3 pages")

    assert found == {
        "mediaType": "application/pdf",
        "pageCount": 3,
        "pages": [
            {"page": 1, "textLayer": True, "width": 595, "height": 842},
            {"page": 2, "textLayer": False, "width": 595, "height": 842},
            {"page": 3, "textLayer": True, "width": 595, "height": 842},
        ],
        "statementFound": False,
    }


@pytest.mark.parametrize(
    ("content", "kind"),
    [(png(10_000, 10_000), "image/png"), (jpeg(size_part(10_000, 10_000)), "image/jpeg")],
)
def test_a_picture_is_one_page_without_a_text(look: Any, content: bytes, kind: str) -> None:
    found = look(content)

    assert (found["mediaType"], found["pageCount"]) == (kind, 1)
    assert found["pages"] == [{"page": 1, "textLayer": False, "width": 10_000, "height": 10_000}]


@pytest.mark.covers("NFR-57")
@pytest.mark.parametrize(
    ("content", "count"),
    [
        (pages(MAX_PAGES), MAX_PAGES),
        (pages(1, page=f"/MediaBox [0 0 {SIDE} 9]"), 1),
        (pages(1) + b"PK\x03\x04 TEST packed file behind the end", 1),
        (pages(1, more="/OpenAction << /S /JavaScript /JS (app.alert\\(1\\)) >>"), 1),
        (with_packed_objects(1), 1),
    ],
    ids=[
        "most pages",
        "largest side",
        "packed file",
        "script",
        "packed objects",
    ],
)
def test_a_file_that_may_be_imported(look: Any, content: bytes, count: int) -> None:
    assert look(content)["pageCount"] == count


# --- One made file for each failure code

REFUSED = [
    ("a program", b"MZ\x90\0 TEST", "file_type_refused"),
    ("HEIC", b"\0\0\0\x18ftypheic", "file_type_refused"),
    ("a packed file", b"PK\x03\x04 TEST", "file_type_refused"),
    ("nothing", b"", "file_type_refused"),
    ("a password", with_password(b"TEST-word"), "file_has_password"),
    # Nobody needs it for reading. But the virus scan cannot see each file of this kind.
    ("only a password of the owner", with_password(b""), "file_has_password"),
    ("a lock without a number", with_password(b"", numbered=False), "file_has_password"),
    ("only locked attachments", with_locked_attachments(4), "file_has_password"),
    ("only locked attachments, a wrong kind", with_locked_attachments(-1), "file_has_password"),
    ("only the begin of a PDF", b"%PDF-1.7\nTEST", "file_damaged"),
    ("half a PDF", pages(1)[:150], "file_damaged"),
    ("no page", pages(0), "file_damaged"),
    ("a list of pages in itself", pages(1).replace(b"[3 0 R ]", b"[2 0 R ]"), "file_damaged"),
    ("a PNG without a size", png(1, 1)[:20], "file_damaged"),
    ("a JPEG without a size", jpeg(), "file_damaged"),
    ("more pages than its number says", pages(1, kids=3), "file_damaged"),
    ("more pages than its number says, packed", with_packed_objects(3), "file_damaged"),
    ("one page too many", pages(MAX_PAGES + 1), "too_many_pages"),
    ("10,000 pages", pages(10_000), "too_many_pages"),
    ("a wrong number of pages", pages(10_000, kids=1), "too_many_pages"),
    (
        "a side that is too long",
        pages(1, page=f"/MediaBox [0 0 9 {SIDE + 0.1:.4f}]"),
        "page_too_large",
    ),
    ("too many pixels", png(10_001, 10_000), "page_too_large"),
    ("the largest numbers", png(2**32 - 1, 2**32 - 1), "page_too_large"),
]


@pytest.mark.covers("NFR-24", "NFR-57")
@pytest.mark.parametrize(
    ("content", "code"), [row[1:] for row in REFUSED], ids=[row[0] for row in REFUSED]
)
def test_a_file_that_nobody_may_import(look: Any, content: bytes, code: str) -> None:
    with pytest.raises(JobFailed) as failed:
        look(content)

    assert failed.value.code == code


# --- A worker that must be killed


@pytest.mark.covers("NFR-24")
def test_an_endless_page_does_not_stop_the_others(
    look: Any, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(scan, "PAGE_TIME", 3)
    found = look(three_pages(b"/X10 Do", endless()), "an endless page")

    assert [page["textLayer"] for page in found["pages"]] == [True, False, True]


def test_a_page_that_does_not_unpack_looks_blank(look: Any) -> None:
    """A known limit: PDFium does not say that something is missing (docs/UNVERIFIED.md)."""
    broken = stream(b"\x78\x9cTEST", "/Filter /FlateDecode")

    assert look(three_pages(b"", {43: broken}))["pages"][1]["textLayer"]


def test_many_endless_pages_end_with_the_time_of_the_file(
    look: Any, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(scan, "PAGE_TIME", 2)
    monkeypatch.setattr(scan, "ALL_TIME", 7)
    kids = f"<< /Type /Pages /Count 99 /Kids [{'41 0 R ' * 99}] /MediaBox [0 0 595 842] >>"
    content = three_pages(b"/X10 Do", {**endless(), 2: kids.encode()})
    begin = time.monotonic()
    found = look(content)

    assert time.monotonic() - begin < 12
    assert [page["textLayer"] for page in found["pages"]] == [False] * 99


@pytest.mark.covers("NFR-24")
def test_a_page_that_unpacks_to_very_much(look: Any) -> None:
    packer = zlib.compressobj(9)
    packed = b"".join(packer.compress(bytes(10_000_000)) for _ in range(200)) + packer.flush()
    bomb = stream(packed, "/Filter /FlateDecode")
    found = look(three_pages(b"", {43: bomb}), "a page of 2 GB")

    assert [page["textLayer"] for page in found["pages"]] == [True, False, True]


@pytest.mark.covers("NFR-24")
def test_packed_objects_of_2_gb_are_a_damaged_file(look: Any) -> None:
    with pytest.raises(JobFailed) as failed:
        look(with_packed_objects(1, 2_000_000_000), "packed objects of 2 GB")
    assert failed.value.code == "file_damaged"


@pytest.mark.parametrize("first", [b"", b"/X10 Do"])
def test_a_file_near_the_limit_of_its_size(look: Any, first: bytes) -> None:
    """90 pictures with 49.5 MB (L11). Each worker makes its copy for the count again."""
    noise = random.Random(1)
    size = "/Type /XObject /Subtype /Image /Width 1000 /Height 550 /BitsPerComponent 8"
    more = {
        at: stream(noise.randbytes(550_000), f"{size} /ColorSpace /DeviceGray")
        for at in range(100, 190)
    }
    # PDFium copies only what another object names.
    names = " ".join(f"{at} 0 R" for at in more)
    more[1] = f"<< /Type /Catalog /Pages 2 0 R /TEST [{names}] >>".encode()
    name = "49.5 MB with an endless page" if first else "49.5 MB"
    found = look(three_pages(first, {**endless(), **more}), name)

    assert [page["textLayer"] for page in found["pages"]] == [True, not first, True]


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize(("memory", "second"), [(scan.MAX_MEMORY, True), (400_000_000, False)])
def test_a_page_that_needs_too_much_memory(
    look: Any, monkeypatch: pytest.MonkeyPatch, memory: int, second: bool
) -> None:
    monkeypatch.setattr(scan, "MAX_MEMORY", memory)
    bomb = stream(zlib.compress(bytes(200_000_000), 9), "/Filter /FlateDecode")
    found = look(three_pages(b"", {43: bomb}))

    assert [page["textLayer"] for page in found["pages"]] == [True, second, True]


def test_a_worker_that_does_not_start_is_our_fault(
    look: Any, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(scan, "MAX_MEMORY", "TEST")  # no number, so the worker ends with a fault

    with pytest.raises(JobFailed) as failed:
        look(pages(1))
    assert failed.value.code == "internal_error"


@pytest.mark.parametrize(
    ("kind", "code"), [("silent", "internal_error"), ("ready", "file_damaged")]
)
def test_a_worker_that_hangs_before_its_first_answer(
    look: Any, monkeypatch: pytest.MonkeyPatch, kind: str, code: str
) -> None:
    def odd(module: str, *words: object, max_bytes: int) -> Worker:
        del module, words
        return Worker("tests.odd_worker", kind, max_bytes=max_bytes)

    monkeypatch.setattr(scan, "Worker", odd)
    monkeypatch.setattr(scan, "START_TIME", 5)
    monkeypatch.setattr(scan, "LOOK_TIME", 1)

    with pytest.raises(JobFailed) as failed:
        look(pages(1))
    assert failed.value.code == code


# --- The process of a worker


def said(kind: str, seconds: float = 20, max_bytes: int = 1000) -> list[bytes]:
    worker = Worker("tests.odd_worker", kind, max_bytes=max_bytes)
    with closing(worker):
        return list(lines(worker, seconds, seconds, time.monotonic() + 60))


@pytest.mark.covers("NFR-24")
def test_a_worker_gets_no_address_and_no_open_file(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("DOCVAULT_GATEWAY_URL", "https://CANARY-gateway")

    ((names, folder),) = map(json.loads, said("environment"))
    # Python sets this one itself when no language is given.
    assert (set(names) - {"LC_CTYPE"}, folder) == ({"PYTHONPATH"}, "/")
    # In, out, faults, and the folder that it looks at.
    assert json.loads(said("files")[0]) == ["0", "1", "2", "3"]


@pytest.mark.parametrize("kind", ["silent", "endless", "half", "fault"])
def test_a_bad_worker_is_noticed(kind: str) -> None:
    begin = time.monotonic()
    with pytest.raises(WorkerDied):
        said(kind, seconds=5)

    assert time.monotonic() - begin < 10


def test_one_line_has_a_limit_of_its_own() -> None:
    worker = Worker("tests.odd_worker", "long", max_bytes=10**7, max_line=100_000)
    with closing(worker):
        assert worker.line(20) == b"x" * 90_000
        with pytest.raises(WorkerDied):
            worker.line(20)


def test_the_end_of_a_worker_ends_its_group() -> None:
    worker = Worker("tests.odd_worker", "child", max_bytes=1000)
    child = Path("/proc", (worker.line(20) or b"").decode())
    # The child and not the worker. An ended process has no words here.
    assert b"time.sleep(600)" in (child / "cmdline").read_bytes()

    worker.close()

    end = time.monotonic() + 5
    while _runs(child) and time.monotonic() < end:
        time.sleep(0.05)
    assert not _runs(child)


def _runs(process: Path) -> bool:
    """A dead child stays in the list until its new parent looks at it."""
    try:
        return ") Z " not in (process / "stat").read_text()
    except FileNotFoundError:
        return False


@pytest.mark.parametrize(
    "answer",
    [
        [b"TEST"],
        [b"[]"],
        [b"{}"],
        [b'{"fault": "TEST"}'],
        [b'{"fault": "virus_found"}'],
        [b'{"fault": []}'],
        [b'{"mediaType": "image/png", "pages": [[1, 1]], "TEST": 1}'],
        [b'{"mediaType": "image/png", "pages": [[1, 1.5]]}'],
        [b'{"mediaType": "image/png", "pages": [[10001, 10000]]}'],
        [b'{"mediaType": "application/pdf", "pages": [[1, 14174]]}'],
        [
            b'{"mediaType": "application/pdf", "pages": [[1, 1]]}',
            b'{"page": 1, "textLayer": true, "TEST": 1}',
        ],
        [b'{"mediaType": [], "pages": [[1, 1]]}'],
        [b'{"mediaType": "image/png", "pages": [[1, 100000001]]}'],
        [b'{"mediaType": "TEST", "pages": [[1, 1]]}'],
        [b'{"mediaType": "image/png", "pages": [[1, 1], [1, 1]]}'],
        [b'{"mediaType": "application/pdf", "pages": []}'],
        [b'{"mediaType": "application/pdf", "pages": [[1, 0]]}'],
        [b'{"mediaType": "application/pdf", "pages": [[1, NaN]]}'],
        [b'{"mediaType": "application/pdf", "pages": [[1, 1]]}'],  # no line for the page
        [b'{"mediaType": "application/pdf", "pages": [[1, 1]]}', b'{"page": 2, "textLayer": true}'],
        [b'{"mediaType": "application/pdf", "pages": [[1, 1]]}', b'{"page": 1, "textLayer": 1}'],
        [
            b'{"mediaType": "application/pdf", "pages": [[1, 1]]}',
            b'{"page": 1.0, "textLayer": true}',
        ],
        [
            b'{"mediaType": "application/pdf", "pages": [[1, 1]]}',
            *[b'{"page": 1, "textLayer": true}'] * 2,
        ],
        [
            b'{"mediaType": "application/pdf", "pages": [[1, 1]]}',
            b'{"page": 1, "textLayer": true}',
            b'{"textLayer": true}',
        ],
        [],
    ],
)
def test_nobody_trusts_the_answer_of_a_worker(answer: list[bytes]) -> None:
    found = scan._File(MAX_PAGES, MAX_PIXELS)

    def take_all() -> None:
        for number, line in enumerate(answer):
            found.take(line, is_file=number == 0)
        found.end()

    with pytest.raises(JobFailed) as failed:
        take_all()
    assert failed.value.code == "internal_error"


@pytest.mark.parametrize(
    "second",
    [
        b'{"mediaType": "application/pdf", "pages": [[1, 1]]}',
        b'{"mediaType": "image/png", "pages": [[1, 1]]}',
        b'{"fault": "file_damaged"}',
    ],
)
def test_the_next_worker_must_say_the_same_of_the_file(second: bytes) -> None:
    found = scan._File(MAX_PAGES, MAX_PIXELS)
    first = b'{"mediaType": "application/pdf", "pages": [[1, 1], [1, 1]]}'
    found.take(first, is_file=True)
    found.died()
    found.take(first, is_file=True)

    with pytest.raises(JobFailed) as failed:
        found.take(second, is_file=True)
    assert failed.value.code == "internal_error"


def test_a_worker_cannot_write_a_file(tmp_path: Path) -> None:
    content, target = tmp_path / "TEST-file", tmp_path / "TEST-written"
    content.write_bytes(pages(1))
    program = (
        "import sys; from pathlib import Path; from docproc import scan_worker as worker;"
        " worker.main(sys.argv[1], 1, 200, 100, 2**31); Path(sys.argv[2]).write_text('TEST')"
    )
    done = run(["-c", program, str(content), str(target)])

    assert b'"textLayer"' in done.stdout
    assert b"File too large" in done.stderr
    assert target.read_bytes() == b""


@pytest.mark.covers("NFR-24")
def test_a_hostile_file_makes_no_try_for_the_network(tmp_path: Path) -> None:
    """The kernel ends the worker at its first socket. The control shows that this wall works."""
    assert run(["-m", "tests.no_network", "control"]).returncode == -signal.SIGSYS

    outer = b'<!DOCTYPE x [<!ENTITY e SYSTEM "http://localhost:1/TEST">]><x>&e;</x>'
    more = "/OpenAction 10 0 R /AcroForm << /Fields [] /XFA 11 0 R >> /Metadata 11 0 R"
    content = file(
        {
            1: f"<< /Type /Catalog /Pages 2 0 R {more} >>".encode(),
            2: b"<< /Type /Pages /Count 1 /Kids [3 0 R] /MediaBox [0 0 100 100] >>",
            3: b"<< /Type /Page /Parent 2 0 R /Contents 12 0 R /AA << /O 10 0 R >> >>",
            10: b"<< /S /URI /URI (http://localhost:1/TEST) /Next << /S /SubmitForm /F"
            b" << /FS /URL /F (http://localhost:1/TEST) >> >> >>",
            11: stream(outer, "/Type /Metadata /Subtype /XML"),
            12: b"<< /Length 0 /F << /FS /URL /F (http://localhost:1/TEST) >> >>\nstream\n\nendstream",
        }
    )
    path = tmp_path / "TEST-file"
    path.write_bytes(content)
    words = [str(path), "1", "200", "100", str(2**31)]
    done = run(["-m", "tests.no_network", *words])

    assert done.returncode == 0
    assert [json.loads(line) for line in done.stdout.splitlines()[1:]][1]["page"] == 1


def run(words: list[str]) -> subprocess.CompletedProcess[bytes]:
    folder = ROOT / "docproc"
    return subprocess.run(
        [sys.executable, "-B", *words], cwd=folder, capture_output=True, timeout=60, check=False
    )


# --- The whole job


def job(content: bytes, work: Any, unit: Certificate, contract: Contract, folder: Path) -> Service:
    service = Service(packet("SCAN", content), {1: locked_file(content)})
    with FakeGateway(unit.file, unit.key, service) as gateway:
        channel = Channel(gateway.url, unit.pem, lambda seconds: None)
        Job(channel, contract, folder, {"SCAN": work}).run()
    return service


def clean(given: Packet, path: Path) -> Clean:
    del given, path
    return Clean({"name": "TEST-engine", "version": "0"}, "1970-01-01T00:00:00Z")


@pytest.mark.covers("NFR-24")
def test_without_signatures_no_file_is_clean(
    unit: Certificate, contract: Contract, tmp_path: Path
) -> None:
    service = job(
        pages(1), scan_with(ClamScan(tmp_path / "TEST-nothing")), unit, contract, tmp_path
    )

    assert end_of(service) == "internal_error"


def test_a_whole_scan(unit: Certificate, contract: Contract, tmp_path: Path) -> None:
    service = job(pages(2), scan_with(clean), unit, contract, tmp_path)

    assert end_of(service) == "ok"
    value = result_of(service, "SCAN")
    assert contract.faults("result.schema.json", value) == set()
    assert (value["body"]["pageCount"], value["outputs"]) == (2, [])


def test_the_code_of_a_refused_file_arrives(
    unit: Certificate, contract: Contract, tmp_path: Path
) -> None:
    service = job(with_password(b"TEST-word"), scan_with(clean), unit, contract, tmp_path)

    assert end_of(service) == "file_has_password"
