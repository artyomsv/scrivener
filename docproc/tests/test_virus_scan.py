"""T-SBX-07: a file is clean only with a proof that the virus scan worked. Without the real clamscan."""

import time
from pathlib import Path

import pytest

from docproc import virus_scan
from docproc.job import JobFailed
from docproc.packet import Packet
from docproc.scan import Clean
from docproc.virus_scan import ClamScan, check
from tests.signatures import DAY, cvd, header, official_names

MARKER, FILE = Path("/work/marker"), Path("/work/in/1")
GOOD = f"{MARKER}: TEST.Marker FOUND"
CLEAN = "1\n{marker}: TEST.Marker FOUND\n{file}: OK\n"


def code_of(*lines: str) -> str:
    try:
        check(list(lines), MARKER, FILE)
    except JobFailed as failed:
        return failed.code
    return "clean"


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize(
    ("lines", "code"),
    [
        ((GOOD, f"{FILE}: OK"), "clean"),
        ((GOOD, f"{FILE}: TEST.Virus FOUND"), "virus_found"),
        ((GOOD, f"{FILE}: Heuristics.Limits.Exceeded.MaxRecursion FOUND"), "file_damaged"),
        (
            (GOOD, f"{FILE}: Heuristics.Limits.Exceeded FOUND", f"{FILE}: TEST.Virus FOUND"),
            "virus_found",
        ),
        ((GOOD, f"{FILE}: Heuristics.Encrypted.PDF FOUND"), "file_has_password"),
        ((GOOD, f"{FILE}: Heuristics.Encrypted.Zip FOUND"), "file_has_password"),
        (
            (GOOD, f"{FILE}: Heuristics.Encrypted.PDF FOUND", f"{FILE}: TEST.Virus FOUND"),
            "virus_found",
        ),
        (
            (
                GOOD,
                f"{FILE}: Heuristics.Encrypted.PDF FOUND",
                f"{FILE}: Heuristics.Limits.Exceeded FOUND",
            ),
            "file_damaged",
        ),
        ((f"{MARKER}: Heuristics.Encrypted.PDF FOUND", f"{FILE}: OK"), "internal_error"),
        ((GOOD, "LibClamAV Error: TEST no memory", f"{FILE}: OK"), "internal_error"),
        ((), "internal_error"),
        ((GOOD,), "internal_error"),
        ((f"{FILE}: OK",), "internal_error"),
        ((f"{MARKER}: OK", f"{FILE}: OK"), "internal_error"),
        ((f"{MARKER}: Heuristics.Limits.Exceeded FOUND", f"{FILE}: OK"), "internal_error"),
        ((GOOD, f"{FILE}: Can't open file ERROR"), "internal_error"),
        ((GOOD, f"{FILE}: OK", f"{FILE}: OK"), "internal_error"),
        ((GOOD, f"{FILE}: OK", f"{FILE}: TEST.Virus FOUND"), "internal_error"),
        ((GOOD, f"{FILE}: Empty file"), "internal_error"),
        ((GOOD, f"{FILE}: OK", "TEST another text"), "internal_error"),
        ((GOOD, f"{FILE}2: OK"), "internal_error"),
    ],
)
def test_what_the_lines_of_clamscan_mean(lines: tuple[str, ...], code: str) -> None:
    assert code_of(*lines) == code


class Place:
    """A folder like that of a job, and a set with the stand-in for clamscan."""

    def __init__(self, folder: Path) -> None:
        self.work = folder / "work"
        (self.work / "in").mkdir(parents=True)
        (self.work / "clam").mkdir()
        self.file = self.work / "in" / "1"
        self.file.write_bytes(b"TEST-file")
        self.set = folder / "set"
        self.answer = folder / "answer"
        self.answer.write_text(CLEAN)

    def scan(self, signatures: Path | None = None) -> Clean:
        packet: Packet = None  # type: ignore[assignment]  # The scan does not look at it.
        return ClamScan(signatures or self.set, "tests.fake_clamscan")(packet, self.file)

    def code(self, signatures: Path | None = None) -> str:
        try:
            self.scan(signatures)
        except JobFailed as failed:
            return failed.code
        return "clean"


@pytest.fixture
def place(tmp_path: Path) -> Place:
    return Place(tmp_path)


def test_a_clean_file_has_the_engine_and_the_date_of_daily(place: Place) -> None:
    official_names(place.set)
    made = int(time.time()) - 3 * DAY
    (place.set / "daily.cvd").write_bytes(cvd("daily.cfg", made))

    found = place.scan()

    assert found.engine == {"name": "ClamAV", "version": "0.0.1"}
    assert found.signatures_at == time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(made))
    assert not (place.work / "marker").exists()


def test_a_link_is_opened_once_before_the_scan(place: Place, tmp_path: Path) -> None:
    """The stand-in for clamscan refuses a folder that is a link."""
    official_names(place.set)
    (tmp_path / "current").symlink_to("set")

    assert place.code(tmp_path / "current") == "clean"


@pytest.mark.parametrize("code", [0, 2])
def test_the_exit_code_must_fit_too(place: Place, code: int) -> None:
    official_names(place.set)
    place.answer.write_text(CLEAN.replace("1", str(code), 1))

    assert place.code() == "internal_error"


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize("fault", ["hangs", "crashes"])
def test_a_scan_that_hangs_or_crashes_is_never_clean(
    place: Place, monkeypatch: pytest.MonkeyPatch, fault: str
) -> None:
    """Also when all good lines are there. A hostile file can do this: ClamAV has such faults."""
    monkeypatch.setattr(virus_scan, "SECONDS", 2)
    official_names(place.set)
    place.answer.write_text(CLEAN.replace("1", fault, 1))

    assert place.code() == "internal_error"


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize("name", ["main.cvd", "daily.cvd", "bytecode.cvd"])
def test_half_a_set_is_never_clean(place: Place, name: str) -> None:
    official_names(place.set)
    (place.set / name).unlink()

    assert place.code() == "internal_error"


@pytest.mark.parametrize("name", ["TEST.ign2", "daily.cld", "daily.cud", "main.cvd.new", ".TEST"])
def test_another_file_in_the_folder_ends_the_job(place: Place, name: str) -> None:
    official_names(place.set)
    (place.set / name).write_text("TEST.Virus\n")

    assert place.code() == "internal_error"


@pytest.mark.parametrize("name", ["daily.cld", "daily.cud"])
def test_another_form_of_daily_in_its_place_ends_the_job(place: Place, name: str) -> None:
    file = official_names(place.set) / "daily.cvd"
    file.rename(place.set / name)

    assert place.code() == "internal_error"


def test_a_folder_or_a_link_with_a_permitted_name_ends_the_job(place: Place) -> None:
    file = official_names(place.set) / "main.cvd"
    file.rename(place.work / "main.cvd")
    file.symlink_to(place.work / "main.cvd")
    assert place.code() == "internal_error"

    file.unlink()
    file.mkdir()
    assert place.code() == "internal_error"


@pytest.mark.parametrize("content", [cvd("main.info", int(time.time())), header(int(time.time()))])
def test_a_file_of_another_set_under_the_name_of_daily(place: Place, content: bytes) -> None:
    (official_names(place.set) / "daily.cvd").write_bytes(content)

    assert place.code() == "internal_error"


@pytest.mark.parametrize(
    ("days", "code"),
    [(6.9, "clean"), (7.1, "signatures_too_old"), (-0.5, "clean"), (-1.1, "internal_error")],
)
def test_the_age_of_the_set(place: Place, days: float, code: str) -> None:
    official_names(place.set, days)

    assert place.code() == code


@pytest.mark.parametrize("made", ["", "TEST", "0", "-1", "1e9"])
def test_a_set_without_a_date(place: Place, made: str) -> None:
    (official_names(place.set) / "daily.cvd").write_bytes(cvd("daily.info", made))

    assert place.code() == "internal_error"


@pytest.mark.covers("NFR-24")
@pytest.mark.parametrize(
    "change", ["adds to TEST.ign2", "adds to main.cvd", "adds and removes TEST.ign2"]
)
def test_a_set_that_changes_during_the_scan(place: Place, change: str) -> None:
    official_names(place.set)
    place.answer.write_text(CLEAN.replace("1", change, 1))

    assert place.code() == "internal_error"


def test_an_empty_file_is_no_fault_of_ours(place: Place) -> None:
    official_names(place.set)
    place.file.write_bytes(b"")

    assert place.code() == "file_type_refused"


def test_without_a_folder(place: Place) -> None:
    assert place.code() == "internal_error"
    place.set.mkdir()
    assert place.code() == "internal_error"
