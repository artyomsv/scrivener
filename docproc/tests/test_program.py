"""T-SBX-12: the program as its own process: core limit, closed outputs, folders and exit code."""

import os
import subprocess
import sys
import time
from pathlib import Path

import pytest

from docproc import program
from tests.fake_gateway import Call, FakeGateway, Reply, Service
from tests.samples import ROOT, Certificate, locked_file, packet

FILE = b"CANARY-text"


def environment(work: Path, url: str, unit: Certificate) -> dict[str, str]:
    return {
        "HOME": str(work / "home"),
        "TMPDIR": str(work / "tmp"),
        "PATH": os.environ["PATH"],
        program.URL: url,
        program.CERTIFICATE: unit.pem,
    }


def start(given: dict[str, str]) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, "-B", "-m", "tests.start"],
        cwd=ROOT / "docproc",
        env=given,
        capture_output=True,
        text=True,
        timeout=60,
        check=False,
    )


class Watching(Service):
    """Looks at the process when it asks for the packet."""

    def __init__(self) -> None:
        super().__init__(packet(file=FILE), {1: locked_file(FILE)})
        self.outputs_at_the_key: list[str] = []
        self.core_limit = ""

    def __call__(self, call: Call) -> Reply | None:
        if call.line == "POST /job/v1/key":
            (process,) = [
                one
                for one in Path("/proc").glob("[0-9]*")
                if one.name != str(os.getpid()) and b"tests.start" in _read(one / "cmdline")
            ]
            self.outputs_at_the_key = [os.readlink(process / "fd" / str(n)) for n in (0, 1, 2)]
            limits = _read(process / "limits").decode().splitlines()
            self.core_limit = next(line for line in limits if line.startswith("Max core file size"))
        return super().__call__(call)


def _read(file: Path) -> bytes:
    try:
        return file.read_bytes()
    except OSError:
        return b""


@pytest.mark.covers("NFR-21")
def test_nothing_is_printed_and_no_core_dump_is_made(tmp_path: Path, unit: Certificate) -> None:
    service = Watching()
    with FakeGateway(unit.file, unit.key, service) as gateway:
        ended = start(environment(tmp_path, gateway.url, unit))

    assert (ended.returncode, ended.stdout, ended.stderr) == (0, "", "")
    assert service.end is not None
    assert service.end.headers["X-Docvault-End"] == "ocr_failed"
    assert service.outputs_at_the_key == ["/dev/null"] * 3
    assert service.core_limit.split()[4:6] == ["1", "1"]
    assert sorted(one.name for one in tmp_path.iterdir()) == ["clam", "home", "in", "tmp"]
    assert (tmp_path / "in" / "1").read_bytes() == FILE
    assert {one.stat().st_mode & 0o777 for one in tmp_path.iterdir()} == {0o700}


def test_a_wrong_gateway_gives_another_exit_code(
    tmp_path: Path, unit: Certificate, other_unit: Certificate
) -> None:
    with FakeGateway(other_unit.file, other_unit.key, Service(packet(), {})) as gateway:
        ended = start(environment(tmp_path, gateway.url, unit))

    assert (ended.returncode, ended.stdout, ended.stderr) == (1, "", "")
    assert gateway.calls == []


@pytest.mark.parametrize("missing", ["HOME", "TMPDIR", program.URL, program.CERTIFICATE])
def test_a_missing_value_stops_the_start(tmp_path: Path, unit: Certificate, missing: str) -> None:
    given = environment(tmp_path, "https://localhost:1", unit)
    del given[missing]

    assert start(given).returncode == 1


def test_a_folder_that_is_not_empty_stops_the_start(tmp_path: Path, unit: Certificate) -> None:
    (tmp_path / "TEST").touch()

    with FakeGateway(unit.file, unit.key, Service(packet(), {})) as gateway:
        ended = start(environment(tmp_path, gateway.url, unit))

    assert ended.returncode == 1
    assert gateway.calls == []


def test_a_wrong_clock_stops_the_start(monkeypatch: pytest.MonkeyPatch) -> None:
    program.check_clock()
    monkeypatch.setattr(time, "time", lambda: 0.0)

    with pytest.raises(ValueError, match="clock"):
        program.check_clock()
