"""T-SBX-07: the virus scan with the official signatures. Only in the full run: ci/docproc.sh signatures."""

import resource
import shutil
import time
from pathlib import Path

import pytest

from docproc import virus_scan
from docproc.job import JobFailed
from docproc.packet import Packet
from docproc.virus_scan import FOLDER, ClamScan
from tests.pdfs import pages, pdf, stream
from tests.samples import MEASURED

HEADER = 512
NAMES = ("main.cvd", "daily.cvd", "bytecode.cvd")


@pytest.fixture
def signatures(tmp_path: Path) -> Path:
    """A copy that a test can change."""
    folder = tmp_path / "set"
    shutil.copytree(FOLDER, folder)
    folder.chmod(0o700)
    for file in folder.iterdir():
        file.chmod(0o600)
    return folder


def code_of(folder: Path, work: Path, content: bytes) -> str:
    for name in ("in", "clam"):
        (work / name).mkdir(parents=True, exist_ok=True)
    file = work / "in" / "1"
    file.write_bytes(content)
    packet: Packet = None  # type: ignore[assignment]  # The scan does not look at it.
    begin = time.monotonic()
    try:
        ClamScan(folder)(packet, file)
    except JobFailed as failed:
        return failed.code
    finally:
        most = resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss // 1024
        MEASURED.append(
            f"clamscan with the official set: {time.monotonic() - begin:.2f} s, max {most} MiB"
        )
    return "clean"


def test_the_shipped_program_with_the_official_set(tmp_path: Path) -> None:
    virus = "".join(virus_scan._MARKER).encode()

    assert code_of(FOLDER, tmp_path, pages(3)) == "clean"
    assert code_of(FOLDER, tmp_path, virus) == "virus_found"
    assert code_of(FOLDER, tmp_path, pdf(b"", objects={10: stream(virus)})) == "virus_found"


def test_an_unchanged_copy_is_clean(signatures: Path, tmp_path: Path) -> None:
    """The control for the tests below: they change this copy."""
    assert code_of(signatures, tmp_path, pages(1)) == "clean"


@pytest.mark.parametrize("name", NAMES)
def test_one_changed_bit_is_never_clean(signatures: Path, tmp_path: Path, name: str) -> None:
    file = signatures / name
    content = bytearray(file.read_bytes())
    content[len(content) // 2] ^= 1
    file.write_bytes(content)

    assert code_of(signatures, tmp_path, pages(1)) == "internal_error"


def test_a_changed_date_is_never_clean(signatures: Path, tmp_path: Path) -> None:
    file = signatures / "daily.cvd"
    content = file.read_bytes()
    made = content[:HEADER].split(b":")[8].strip()
    changed = content[:HEADER].replace(b":" + made, b":%d" % (int(made) + 1))
    assert len(changed) == HEADER
    assert changed != content[:HEADER]
    file.write_bytes(changed + content[HEADER:])

    assert code_of(signatures, tmp_path, pages(1)) == "internal_error"


@pytest.mark.parametrize("name", ["main.cvd", "bytecode.cvd"])
def test_another_official_file_as_daily_is_never_clean(
    signatures: Path, tmp_path: Path, name: str
) -> None:
    shutil.copyfile(signatures / name, signatures / "daily.cvd")

    assert code_of(signatures, tmp_path, pages(1)) == "internal_error"


@pytest.mark.parametrize("name", NAMES)
def test_half_a_set_is_never_clean(signatures: Path, tmp_path: Path, name: str) -> None:
    (signatures / name).unlink()

    assert code_of(signatures, tmp_path, pages(1)) == "internal_error"
