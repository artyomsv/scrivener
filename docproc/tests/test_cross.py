"""T-CRY-03: Java seals and locks, and Python opens. Python locks, and Java opens.

The Java side is tests/java/CrossSide.java with the code of vault-crypto and job-contract.
ci/docproc.sh compiles both and gives their place.
"""

import hashlib
import os
import shutil
import subprocess
from collections.abc import Iterator
from pathlib import Path

import pytest

from docproc import crypto, job, padding
from tests.samples import JOB_ID, OBJECT_ID, VAULT_ID, content, key, unwrap

FIRST = 1_048_520  # readable bytes in the first full part
SIZES = (
    0,
    1,
    FIRST,
    FIRST + 1,
    1_048_575,
    1_048_576,
    1_048_577,
    3_000_000,  # 3 parts
    50_000_000,
)
PACKET_TEXT = b"TEST-packet" * 20_000
RESULT_TEXT = b"TEST-result" * 20_000

ATTEMPT = 7
PACKET = crypto.JobPacketContext(VAULT_ID, JOB_ID, ATTEMPT, "")
INPUT = crypto.ContentContext(VAULT_ID, "stored_object", OBJECT_ID, "content", 1)
RESULT = crypto.ResultContext(VAULT_ID, JOB_ID, ATTEMPT, "OCR", 0)
OUTPUT = crypto.ResultContext(VAULT_ID, JOB_ID, ATTEMPT, "OCR", 1)

SECRET, INPUT_KEY = key(0xC0), key(0x60)


class Cross:
    """Both sides ran once, and their files are in the folder."""

    def __init__(self, folder: Path, pair: crypto.KeyPair, lines: dict[str, str]) -> None:
        self.folder = folder
        self.pair = pair
        self.lines = lines

    def bytes(self, name: str) -> bytes:
        return (self.folder / name).read_bytes()


@pytest.fixture(scope="module")
def cross(tmp_path_factory: pytest.TempPathFactory) -> Iterator[Cross]:
    folder = tmp_path_factory.mktemp("TEST-cross")
    try:
        yield both_sides(folder)
    finally:
        shutil.rmtree(folder)  # about 290 MB, and in the image they are in memory


def both_sides(folder: Path) -> Cross:
    pair = crypto.new_key_pair()
    files = {"secret": SECRET, "input-key": INPUT_KEY, "python-public": pair.public}
    files |= {"packet": PACKET_TEXT, "result": RESULT_TEXT}
    files |= {f"content-{size}": content(size) for size in SIZES}
    files["sizes"] = " ".join(map(str, SIZES)).encode()
    for name, data in files.items():
        (folder / name).write_bytes(data)

    java = Path(os.environ["JAVA_HOME"], "bin", "java")
    program = Path(__file__).parent / "java" / "CrossSide.java"
    command = [str(java), "-cp", os.environ["DOCVAULT_TEST_CLASSPATH"], str(program), str(folder)]
    with subprocess.Popen(
        command, stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True
    ) as process:
        assert process.stdout is not None
        ready = process.stdout.readline()
        if ready == "ready\n":
            python_side(folder)
        rest, _ = process.communicate("go\n", timeout=300)
    assert (ready, process.returncode) == ("ready\n", 0)
    lines = dict(line.split(" ", 1) for line in rest.splitlines())
    return Cross(folder, pair, lines)


def python_side(folder: Path) -> None:
    java_public, result_key, output_key = (
        (folder / name).read_bytes() for name in ("java-public", "result-key", "output-key")
    )
    sealed = crypto.seal(java_public, PACKET_TEXT, PACKET)
    (folder / "python-packet").write_bytes(sealed)
    locked = crypto.lock(result_key, padding.wrap(RESULT_TEXT), RESULT)
    (folder / "python-result").write_bytes(locked)
    for size in SIZES:
        for name, stream_key, context in (
            ("input", INPUT_KEY, INPUT),
            ("output", output_key, OUTPUT),
        ):
            with (
                (folder / f"content-{size}").open("rb") as source,
                (folder / f"python-{name}-{size}").open("wb") as target,
            ):
                crypto.lock_stream(stream_key, source, target, context)
    damaged = bytearray((folder / f"python-input-{FIRST + 1}").read_bytes())
    damaged[-1] ^= 1
    (folder / "python-damaged").write_bytes(damaged)


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


@pytest.mark.covers("NFR-06")
def test_java_opens_what_python_made(cross: Cross) -> None:
    expected = {"python-packet": sha256(PACKET_TEXT), "python-result": sha256(RESULT_TEXT)}
    for size in SIZES:
        expected[f"python-input-{size}"] = sha256(content(size))
        expected[f"python-output-{size}"] = sha256(content(size))
    # The control: Java does not say "opened" to all.
    expected["python-damaged"] = "NOT_OPENED"

    assert {name: hashed for name, hashed in cross.lines.items() if name in expected} == expected


def test_python_opens_the_packet_of_java(cross: Cross) -> None:
    assert crypto.unseal(cross.pair, cross.bytes("java-packet"), PACKET) == PACKET_TEXT


def test_python_opens_the_result_of_java(cross: Cross) -> None:
    frame = crypto.open_locked(cross.bytes("result-key"), cross.bytes("java-result"), RESULT)

    assert unwrap(frame, len(RESULT_TEXT)) == RESULT_TEXT


@pytest.mark.parametrize("size", SIZES)
@pytest.mark.parametrize("name", ["input", "output"])
def test_python_opens_the_streams_of_java(
    cross: Cross, tmp_path: Path, name: str, size: int
) -> None:
    stream_key = INPUT_KEY if name == "input" else cross.bytes("output-key")
    context = INPUT if name == "input" else OUTPUT
    locked = cross.folder / f"java-{name}-{size}"

    with locked.open("rb") as source, (tmp_path / "opened").open("wb") as target:
        opened = crypto.open_stream(stream_key, source, target, context)

    assert opened == size
    assert (tmp_path / "opened").read_bytes() == content(size)
    assert locked.stat().st_size == crypto.stream_size(size)


def test_the_limits_are_those_of_the_job_contract(cross: Cross) -> None:
    assert cross.lines["limit-result-body"] == str(job.MAX_RESULT_BODY)
    assert cross.lines["limit-token"] == str(job.WAIT_FOR_PACKET)
