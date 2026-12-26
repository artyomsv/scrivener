"""T-SBX-11: a job through the installed program of the module "gateway".

Its certificate comes from keytool, as the runner makes it. ci/docproc.sh gives the folder of its
libraries. Java starts it without the start script, as in the image, which has no shell.
"""

import base64
import io
import json
import os
import subprocess
from collections.abc import Iterator
from contextlib import contextmanager
from pathlib import Path

import pytest

from docproc.channel import Channel, Refused, WrongGateway
from docproc.contract import Contract
from docproc.job import Job
from tests.fake_gateway import FakeGateway, Service
from tests.samples import Certificate, content, locked_file, packet
from tests.test_job import end_of, ocr, result_of

GATEWAY = "https://localhost:8443"
FILE = content(3_000_000)
PASSWORD = "CANARY-password"
TOKEN = "CANARY-job-token"
NO_SUCH_OUTPUT = 99


class Unit:
    """The certificate of one unit, with the words of part 04, section 9.2."""

    def __init__(self, folder: Path) -> None:
        self._store = folder / "unit.p12"
        make = "-genkeypair -keyalg EC -groupname secp256r1 -dname CN=gateway -validity 1"
        self._keytool(*make.split(" "), "-storetype", "PKCS12", "-ext", "san=dns:localhost")
        self.pem = self._keytool("-exportcert", "-rfc")

    def _keytool(self, *words: str) -> str:
        program = str(Path(os.environ["JAVA_HOME"], "bin", "keytool"))
        store = ["-alias", "gateway", "-keystore", str(self._store), "-storepass", PASSWORD]
        return subprocess.run(
            [program, *words, *store], check=True, capture_output=True, text=True, timeout=60
        ).stdout

    def start_text(self) -> bytes:
        secrets = {
            "jobToken": TOKEN,
            "keyStore": base64.b64encode(self._store.read_bytes()).decode(),
            "keyStorePassword": PASSWORD,
        }
        return json.dumps(secrets).encode()


@pytest.fixture
def made_unit(tmp_path: Path) -> Unit:
    return Unit(tmp_path)


@pytest.fixture
def service() -> Service:
    return Service(packet(file=FILE), {1: locked_file(FILE)})


@pytest.fixture
def behind(
    made_unit: Unit, unit: Certificate, service: Service, tmp_path: Path
) -> Iterator[FakeGateway]:
    """The service, with the real gateway in front of it."""
    with FakeGateway(unit.file, unit.key, service) as fake:
        values = {
            "JAVA_HOME": os.environ["JAVA_HOME"],
            "PATH": os.environ["PATH"],
            "DOCVAULT_GATEWAY_JOB_ORIGIN": fake.url,
            "DOCVAULT_GATEWAY_JOB_CA": unit.pem,
            "DOCVAULT_GATEWAY_LISTEN_SUBNET": "127.0.0.0/8",
            "DOCVAULT_GATEWAY_START": "STDIN",
            "DOCVAULT_GATEWAY_END_AFTER": "120",
        }
        with running(values, made_unit.start_text()):
            yield fake


@contextmanager
def running(values: dict[str, str], secrets: bytes) -> Iterator[None]:
    """The program ends itself after its time, so this never waits for ever."""
    java = str(Path(os.environ["JAVA_HOME"], "bin", "java"))
    libraries = str(Path(os.environ["DOCVAULT_TEST_GATEWAY"], "*"))
    program = [java, "-cp", libraries, "docvault.gateway.Gateway"]
    with subprocess.Popen(
        program, env=values, stdin=subprocess.PIPE, stdout=subprocess.PIPE
    ) as process:
        assert process.stdin is not None
        assert process.stdout is not None
        try:
            process.stdin.write(secrets)
            process.stdin.close()
            lines = []
            while (line := process.stdout.readline()) != b"gw listening\n":
                lines.append(line)
                assert line, lines
            yield
        finally:
            process.kill()


@pytest.mark.covers("NFR-07")
def test_a_whole_job_through_the_real_gateway(
    behind: FakeGateway, made_unit: Unit, service: Service, contract: Contract, tmp_path: Path
) -> None:
    folder = tmp_path / "in"
    folder.mkdir()

    Job(Channel(GATEWAY, made_unit.pem), contract, folder, {"OCR": ocr}).run()

    assert end_of(service) == "ok"
    assert [one["sizeBytes"] for one in result_of(service)["outputs"]] == [9, len(FILE)]
    assert {call.headers["Authorization"] for call in behind.calls} == {f"Bearer {TOKEN}"}


def test_a_failure_through_the_real_gateway(
    behind: FakeGateway, made_unit: Unit, service: Service, contract: Contract, tmp_path: Path
) -> None:
    Job(Channel(GATEWAY, made_unit.pem), contract, tmp_path, {}).run()

    assert end_of(service) == "internal_error"
    assert behind.lines == ["POST /job/v1/key", "POST /job/v1/result"]


@pytest.mark.covers("NFR-07")
def test_an_early_refusal_of_the_real_gateway_arrives(behind: FakeGateway, made_unit: Unit) -> None:
    """The gateway answers and closes before it has read the body. One time says nothing."""

    def no_second_try(seconds: float) -> None:
        raise AssertionError("No refusal arrived")

    channel = Channel(GATEWAY, made_unit.pem, no_second_try)
    body = bytes(8_000_000)
    for _ in range(50):
        with pytest.raises(Refused) as refused:
            channel.put_output(NO_SUCH_OUTPUT, io.BytesIO(body), len(body))
        assert (refused.value.status, refused.value.code) == (413, "file_too_large")

    assert behind.calls == []


def test_the_real_gateway_of_another_unit_gets_nothing(
    behind: FakeGateway, unit: Certificate
) -> None:
    with pytest.raises(WrongGateway):
        Channel(GATEWAY, unit.pem).ask_packet(bytes(32))

    assert behind.calls == []
