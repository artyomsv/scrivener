"""T-SBX-07: the real clamscan in the image, with small rules that nobody signed. ci/docproc.sh starts it.

The rules and the list of their names are only for these tests: the shipped list permits only the
official files.
"""

import gzip
import io
import struct
import subprocess
import sys
import time
import zipfile
import zlib
from collections.abc import Callable
from pathlib import Path

import pytest

from docproc import signature_set
from docproc.contract import Contract
from docproc.job import JobFailed
from docproc.packet import Packet
from docproc.scan import look_at, scan_with
from docproc.virus_scan import MAX_MEMORY, ClamScan
from docproc.virus_worker import PROGRAM
from tests.fake_gateway import FakeGateway, Service
from tests.pdfs import pages, pdf, stream, with_password
from tests.samples import MEASURED, ROOT, Certificate, locked_file, packet
from tests.signatures import (
    MARKER_RULE,
    PAGE_RULE,
    PROGRAM_RULE,
    SPLIT_RULE,
    TEXT_RULE,
    VIRUS_RULE,
    WORD,
    header,
    official_names,
)
from tests.test_job import end_of, result_of
from tests.test_program import environment
from tests.test_scan import job

type Make = Callable[[int], bytes]
FLATE = "/Filter /FlateDecode"


@pytest.fixture
def rules(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> Path:
    """The file with the rules. clamscan does not know the ending ".date"."""
    monkeypatch.setattr(signature_set, "NAMES", ("TEST.ndb", "TEST.date"))
    monkeypatch.setattr(signature_set, "DATED", "TEST.date")
    monkeypatch.setattr(signature_set, "OPTIONS", ())
    folder = tmp_path / "set"
    folder.mkdir()
    (folder / "TEST.date").write_bytes(header(int(time.time())))
    file = folder / "TEST.ndb"
    file.write_text(MARKER_RULE + VIRUS_RULE)
    return file


def code_of(rules: Path, content: bytes | None) -> str:
    work = rules.parent.with_name("work")
    for name in ("in", "clam"):
        (work / name).mkdir(parents=True, exist_ok=True)
    file = work / "in" / "1"
    if content is not None:
        file.write_bytes(content)
    packet: Packet = None  # type: ignore[assignment]  # The scan does not look at it.
    begin = time.monotonic()
    try:
        ClamScan(rules.parent)(packet, file)
    except JobFailed as failed:
        return failed.code
    finally:
        MEASURED.append(f"clamscan with two rules: {time.monotonic() - begin:.2f} s")
        assert not list((work / "clam").iterdir())
    return "clean"


def packed_in_a_pdf(text: bytes) -> bytes:
    packed = stream(zlib.compress(text), FLATE)
    return pdf(b"", objects={10: packed})


@pytest.mark.covers("NFR-24")
def test_a_virus_is_found_and_a_clean_file_is_clean(rules: Path) -> None:
    virus = f"TEST {WORD} text".encode()

    assert code_of(rules, pages(1)) == "clean"
    assert code_of(rules, packed_in_a_pdf(b"TEST text")) == "clean"
    assert code_of(rules, virus) == "virus_found"
    assert code_of(rules, packed_in_a_pdf(virus)) == "virus_found"


def test_a_file_that_was_not_scanned_completely_is_not_clean(rules: Path) -> None:
    content = b"TEST text"
    for _ in range(20):  # clamscan opens 17 of them
        content = gzip.compress(content)

    assert code_of(rules, content) == "file_damaged"


@pytest.mark.parametrize(
    "text",
    ["", VIRUS_RULE, "TEST no rule\n", MARKER_RULE + "TEST no rule\n"],
    ids=["empty", "no rule for the marker", "no rule at all", "a damaged line"],
)
def test_rules_that_do_not_work_are_never_clean(rules: Path, text: str) -> None:
    rules.write_text(text)

    assert code_of(rules, pages(1)) == "internal_error"


@pytest.mark.covers("NFR-24")
def test_a_locked_file_that_clamscan_cannot_open_is_never_clean(rules: Path) -> None:
    virus = WORD.encode()

    assert code_of(rules, with_password(b"", inside=virus, numbered=False)) == "file_has_password"
    assert code_of(rules, with_password(b"TEST-word", inside=virus)) == "file_has_password"
    # clamscan can unlock these two.
    assert (
        code_of(rules, with_password(b"", inside=zlib.compress(virus), words=FLATE))
        == "virus_found"
    )
    assert code_of(rules, with_password(b"", inside=zlib.compress(b"TEST"), words=FLATE)) == "clean"


PACKED = with_password(b"", inside=zlib.compress(WORD.encode()), words=FLATE)
HIDDEN = {
    # clamscan unlocks it, and then scans the locked bytes.
    "a content without a filter": with_password(b"", inside=WORD.encode()),
    # clamscan looks for the lock only in the last 2,048 bytes, and only for this one spelling.
    "a lock far from the end": PACKED.replace(
        b">>\nstartxref", b"/TEST (%s) >>\nstartxref" % (b"0" * 3000)
    ),
    "a lock with another spelling": PACKED.replace(b"/Encrypt", b"/Encr#79pt"),
    # It never unlocks a list of the places in the file.
    "a content that looks like a list": with_password(
        b"", inside=zlib.compress(WORD.encode()), words="/XRef 0 " + FLATE
    ),
}


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize("content", HIDDEN.values(), ids=HIDDEN)
def test_a_lock_that_clamscan_does_not_see(rules: Path, content: bytes) -> None:
    """clamscan says OK, so our own step after it refuses each locked file.

    When the first line turns red, a new clamscan sees more.
    """
    assert code_of(rules, content) == "clean"
    with pytest.raises(JobFailed) as failed:
        look_at(rules.parent.with_name("work") / "in" / "1", 200, 100_000_000)
    assert failed.value.code == "file_has_password"


@pytest.mark.covers("NFR-24")
def test_a_packed_file_with_a_password_inside_of_a_pdf_is_never_clean(rules: Path) -> None:
    packed = io.BytesIO()
    with zipfile.ZipFile(packed, "w") as archive:
        archive.writestr("TEST", b"TEST text")
    good = packed.getvalue()
    # The first bit of the flags says that the file is locked: in the list and at the file itself.
    locked = bytearray(good)
    locked[6] |= 1
    locked[good.index(b"PK\x01\x02") + 8] |= 1

    assert code_of(rules, packed_in_a_pdf(good)) == "clean"
    assert code_of(rules, packed_in_a_pdf(bytes(locked))) == "file_has_password"


def page_of(size: int) -> bytes:
    """SPLIT_RULE fits only when clamscan takes the marks out of the page."""
    text = f"<html><body><p>{WORD[:8]}<b></b>{WORD[8:]}</p>{{}}</body></html>"
    return text.format("<p>TEST text</p>\n" * (size // 17)).encode()


def text_of(size: int) -> bytes:
    """The word is there only in small letters: clamscan changes the text before it looks at it."""
    return (WORD + "\n" + "TEST text\n" * (size // 10)).encode()


def program_of(size: int) -> bytes:
    """A program behind another one. PROGRAM_RULE fits only when clamscan takes it out."""
    start = (b"MZ" + WORD.encode()).ljust(60, b"\0") + struct.pack("<I", 64)
    # For 32 bits, with one part and 224 bytes of settings.
    head = b"PE\0\0" + struct.pack("<HHIIIHH", 0x14C, 1, 0, 0, 0, 224, 0x0102)
    sizes = 512, 0, 0, 4096, 4096, 4096, 0x400000, 4096, 512
    versions = 4, 0, 0, 0, 4, 0
    settings = struct.pack("<HBB9I6H", 0x10B, 0, 0, *sizes, *versions)
    settings += struct.pack("<4IHH6I", 0, 8192, 512, 0, 2, 0, 0, 0, 0, 0, 0, 16)
    part = struct.pack("<8s6IHHI", b".text", 4096, 4096, 512, 512, 0, 0, 0, 0, 0x60000020)
    program = (start + head + settings.ljust(224, b"\0") + part).ljust(1024, b"\0")
    return b"MZ".ljust(1000, b"\0") + program + bytes(size)


# Its own limits are 8 MB and 40 MB for a page, 20 MB for a text and 40 MB for a program. Over them it
# says nothing.
@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize(
    ("make", "size"),
    [
        (page_of, 1),
        (page_of, 9),
        (page_of, 45),
        (text_of, 1),
        (text_of, 25),
        (program_of, 1),
        (program_of, 45),
    ],
)
def test_a_large_text_is_scanned_like_a_small_one(rules: Path, make: Make, size: int) -> None:
    rules.write_text(MARKER_RULE + SPLIT_RULE + TEXT_RULE + PROGRAM_RULE)
    content = make(size * 1024**2)

    assert code_of(rules, content) == "virus_found"
    assert code_of(rules, content.replace(WORD[:8].encode(), b"TESTTEST")) == "clean"


def test_a_text_over_the_largest_size_is_never_clean(rules: Path) -> None:
    rules.write_text(MARKER_RULE + SPLIT_RULE + TEXT_RULE)

    assert code_of(rules, packed_in_a_pdf(page_of(101 * 1024**2))) == "file_damaged"


@pytest.mark.covers("NFR-24")
def test_files_that_only_look_official_are_refused(tmp_path: Path) -> None:
    """The shipped list and options. Our own checks find nothing here, so clamscan itself must."""
    folder = official_names(tmp_path / "official")
    (tmp_path / "rules").mkdir()

    assert code_of(folder / "TEST", pages(1)) == "internal_error"
    said = subprocess.run(
        [PROGRAM, f"--database={folder}/", "--no-summary", __file__], capture_output=True, text=True
    )
    assert (said.returncode, said.stdout) == (2, "")
    assert "Can't verify database integrity" in said.stderr


def test_a_message_of_a_fault_comes_with_the_answers() -> None:
    """So it is a line that nobody knows, and the scan is red."""
    words = "docproc.virus_worker", str(MAX_MEMORY), "--database=/TEST/", __file__
    said = subprocess.run([sys.executable, "-m", *words], capture_output=True, text=True)

    assert "ERROR: " in said.stdout
    assert said.stderr == ""


def test_a_missing_file_is_not_clean(rules: Path) -> None:
    assert code_of(rules, None) == "internal_error"


def test_the_shipped_options_load_no_rules_that_nobody_signed(
    rules: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(signature_set, "OPTIONS", ("--official-db-only=yes",))

    assert code_of(rules, pages(1)) == "internal_error"


# The C library has a table for each character set. Without them only a rule for plain text finds the
# word in these three, and this set has no such rule.
@pytest.mark.parametrize(
    ("code", "kind"), [("utf-16-be", "xml"), ("utf-32", "xml"), ("utf-32", "html")]
)
def test_a_virus_in_another_character_set(rules: Path, code: str, kind: str) -> None:
    name = code.replace("utf-16-", "utf-16")
    head = {
        "xml": f"<?xml version='1.0' encoding='{name}'?><html>",
        "html": "<html><head><meta http-equiv='Content-Type' content='text/html;"
        f" charset={name}'></head>",
    }
    text = f"{head[kind]}<body><p>M\u00fcller {{}}</p></body></html>"
    rules.write_text(MARKER_RULE + PAGE_RULE)

    assert code_of(rules, text.format("TEST").encode(code)) == "clean"
    assert code_of(rules, text.format(WORD).encode(code)) == "virus_found"


@pytest.mark.covers("NFR-24", "NFR-21")
@pytest.mark.parametrize("place", ["nowhere", "log", "answer"])
def test_the_name_of_a_virus_stays_in_the_program(
    rules: Path, unit: Certificate, tmp_path: Path, place: str
) -> None:
    """The real program from its start to its end. In the cases "log" and "answer" a fault is planted."""
    virus = packed_in_a_pdf(f"TEST {WORD} text".encode())
    work = tmp_path / "work"
    work.mkdir()
    service = Service(packet("SCAN", virus), {1: locked_file(virus)})
    with FakeGateway(unit.file, unit.key, service) as gateway:
        ended = subprocess.run(
            [sys.executable, "-B", "-m", "tests.scan_program", str(rules.parent), place],
            cwd=ROOT / "docproc",
            env=environment(work, gateway.url, unit),
            capture_output=True,
            timeout=60,
            check=False,
        )

    assert ended.returncode == 0
    log = ended.stdout + ended.stderr
    sent = b"".join(repr((call.line, call.headers)).encode() + call.body for call in gateway.calls)
    found = [name for name, text in (("log", log), ("answer", sent)) if b"TEST.Virus" in text]
    assert found == ([] if place == "nowhere" else [place])
    if place == "nowhere":
        assert (end_of(service), service.end and service.end.body) == ("virus_found", b"")
        assert log == b""
        assert WORD.encode() not in sent
        # A name in a locked output would not be seen above. So there may be no output.
        assert [call.line for call in gateway.calls] == [
            "POST /job/v1/key",
            "GET /job/v1/inputs/1",
            "POST /job/v1/result",
        ]


def test_a_whole_job(rules: Path, unit: Certificate, contract: Contract, tmp_path: Path) -> None:
    work = tmp_path / "work"
    for name in ("in", "clam"):
        (work / name).mkdir(parents=True)

    service = job(pages(2), scan_with(ClamScan(rules.parent)), unit, contract, work / "in")

    assert end_of(service) == "ok"
    value = result_of(service, "SCAN")
    assert contract.faults("result.schema.json", value) == set()
    assert value["tool"]["engine"]["name"] == "ClamAV"
