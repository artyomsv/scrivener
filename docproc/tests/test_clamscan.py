"""T-UPL-05: the real clamscan in the image, with small rules that nobody signed. ci/docproc.sh starts it.

The rules and the list of their names are only for these tests: the shipped list permits only the
official files.
"""

import gzip
import time
import zlib
from pathlib import Path

import pytest

from docproc import signature_set
from docproc.contract import Contract
from docproc.job import JobFailed
from docproc.packet import Packet
from docproc.scan import scan_with
from docproc.virus_scan import ClamScan
from tests.pdfs import pages, pdf, stream
from tests.samples import MEASURED, Certificate
from tests.signatures import MARKER_RULE, PAGE_RULE, VIRUS_RULE, WORD, header
from tests.test_job import end_of, result_of
from tests.test_scan import job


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
    packed = stream(zlib.compress(text), "/Filter /FlateDecode")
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


def test_a_whole_job(rules: Path, unit: Certificate, contract: Contract, tmp_path: Path) -> None:
    work = tmp_path / "work"
    for name in ("in", "clam"):
        (work / name).mkdir(parents=True)

    service = job(pages(2), scan_with(ClamScan(rules.parent)), unit, contract, work / "in")

    assert end_of(service) == "ok"
    value = result_of(service, "SCAN")
    assert contract.faults("result.schema.json", value) == set()
    assert value["tool"]["engine"]["name"] == "ClamAV"
