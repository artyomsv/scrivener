"""T-SBX-12: the program as its own process: core limit, closed outputs, folders and exit code."""

import json
import os
import subprocess
import sys
import time
from pathlib import Path
from typing import Any

import pytest

from docproc import program
from tests.fake_gateway import Call, FakeGateway, Reply, Service
from tests.image_gateway import Printing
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


def start(given: dict[str, str], *words: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, "-B", "-m", "tests.start", *(words or ("print",))],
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
        self.core_limit = ""

    def __call__(self, call: Call) -> Reply | None:
        if call.line == "POST /job/v1/key":
            (process,) = [
                one
                for one in Path("/proc").glob("[0-9]*")
                if one.name != str(os.getpid()) and b"tests.start" in _read(one / "cmdline")
            ]
            limits = _read(process / "limits").decode().splitlines()
            self.core_limit = next(line for line in limits if line.startswith("Max core file size"))
        return super().__call__(call)


def _read(file: Path) -> bytes:
    try:
        return file.read_bytes()
    except OSError:
        return b""


@pytest.mark.covers("NFR-21")
def test_nothing_is_printed_and_no_core_dump_is_made(
    tmp_path: Path, tmp_path_factory: pytest.TempPathFactory, unit: Certificate
) -> None:
    service, outputs = Watching(), tmp_path_factory.mktemp("TEST-outputs") / "TEST-outputs"
    with FakeGateway(unit.file, unit.key, service) as gateway:
        ended = start(environment(tmp_path, gateway.url, unit), "print", str(outputs))

    assert (ended.returncode, ended.stdout, ended.stderr) == (0, "", "")
    assert service.end is not None
    assert service.end.headers["X-Docvault-End"] == "ocr_failed"
    assert json.loads(outputs.read_bytes()) == {"outputs": ["/dev/null"] * 3, "readable": 0}
    assert service.core_limit.split()[4:6] == ["1", "1"]
    assert sorted(one.name for one in tmp_path.iterdir()) == ["clam", "home", "in", "tmp"]
    assert (tmp_path / "in" / "1").read_bytes() == FILE
    assert {one.stat().st_mode & 0o777 for one in tmp_path.iterdir()} == {0o700}


@pytest.mark.parametrize(
    "call", [Call("PUT 1", {}, b"TEST " + FILE), Call("PUT 1", {"TEST": FILE.decode()}, b"")]
)
def test_the_gateway_of_the_image_test_sees_an_open_text(
    capsys: pytest.CaptureFixture[str], call: Call
) -> None:
    """The planted fault for the search in ci/test-images.sh."""
    service = Printing()
    service.faults[call.line] = [None]
    service(call)
    assert capsys.readouterr().out == "PUT 1\nThe text of the file is not locked\n"


@pytest.mark.covers("NFR-21")
@pytest.mark.parametrize(("kind", "result"), [("peep", "refused"), ("peep-open", "open")])
def test_a_parser_cannot_look_into_the_program(
    tmp_path: Path,
    tmp_path_factory: pytest.TempPathFactory,
    unit: Certificate,
    kind: str,
    result: str,
) -> None:
    """The second case is the control: without the setting each way is open."""
    found = tmp_path_factory.mktemp("TEST-found") / "TEST-found"
    service = Service(packet(file=FILE), {1: locked_file(FILE)})
    with FakeGateway(unit.file, unit.key, service) as gateway:
        ended = start(environment(tmp_path, gateway.url, unit), kind, str(found))

    assert ended.returncode == 0
    ways = ("environ", "mem", "maps", "process_vm_readv", "ptrace")
    assert json.loads(found.read_bytes()) == dict.fromkeys(ways, result)


def test_a_program_that_cannot_hide_its_memory_asks_for_no_packet(
    tmp_path: Path, unit: Certificate
) -> None:
    with FakeGateway(unit.file, unit.key, Service(packet(), {})) as gateway:
        ended = start(environment(tmp_path, gateway.url, unit), "cannot-hide")

    assert ended.returncode == 1
    assert gateway.calls == []


@pytest.mark.covers("NFR-21")
@pytest.mark.parametrize(
    ("kind", "found", "code"),
    [
        ("leave", [[True, True], [False, False]], "ocr_failed"),
        ("hold", [[True], [False]], "ocr_failed"),
        ("leave-stay", None, "internal_error"),
    ],
)
def test_no_process_of_a_worker_stays(
    tmp_path: Path,
    tmp_path_factory: pytest.TempPathFactory,
    unit: Certificate,
    kind: str,
    found: Any,
    code: str,
) -> None:
    """A process and its child, each in its own session, or one that holds the worker with "ptrace".

    If one stays, the job ends.
    """
    file = tmp_path_factory.mktemp("TEST-found") / "TEST-found"
    service = Service(packet(file=FILE), {1: locked_file(FILE)})
    with FakeGateway(unit.file, unit.key, service) as gateway:
        ended = start(environment(tmp_path, gateway.url, unit), kind, str(file))

    assert ended.returncode == 0
    assert service.end is not None
    assert service.end.headers["X-Docvault-End"] == code
    if found is not None:
        assert json.loads(file.read_bytes()) == found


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
