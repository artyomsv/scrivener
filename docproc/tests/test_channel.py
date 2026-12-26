"""T-SBX-11: the sandbox trusts only the certificate of its unit. Also the tries of each call."""

import io
import socket
import ssl
import time
from collections.abc import Callable, Iterator
from http.client import HTTPSConnection
from pathlib import Path

import pytest

from docproc.channel import (
    WITHOUT_GATEWAY,
    BadAnswer,
    Channel,
    GatewayGone,
    Refused,
    WrongGateway,
    WrongSize,
    _NotReached,
)
from docproc.crypto import Readable
from tests.fake_gateway import Answering, FakeGateway, Reply, Service, problem
from tests.samples import Certificate, certificate, content, packet

type Start = Callable[[Answering], FakeGateway]

INPUT = "GET /job/v1/inputs/1"
RESULT = "POST /job/v1/result"


@pytest.fixture
def start(unit: Certificate) -> Iterator[Start]:
    running: list[FakeGateway] = []

    def begin(answer: Answering) -> FakeGateway:
        gateway = FakeGateway(unit.file, unit.key, answer)
        running.append(gateway)
        return gateway.__enter__()

    yield begin
    for gateway in running:
        gateway.__exit__()


def script(*replies: Reply | None) -> Answering:
    waiting = list(replies)
    return lambda call: waiting.pop(0)


def read_all(source: Readable) -> bytes:
    return source.read()


def no_pause(seconds: float) -> None:
    del seconds


# --- Which gateway is the right one


@pytest.mark.covers("NFR-07")
def test_the_certificate_of_the_unit_is_good(start: Start, unit: Certificate) -> None:
    """The control of the tests below: this server sees a call when there is one."""
    gateway = start(script(Reply(204)))

    Channel(gateway.url, unit.pem).send_failure("internal_error")

    assert gateway.lines == [RESULT]


def assert_nothing_is_sent(server: Certificate, trusted: Certificate) -> FakeGateway:
    pauses: list[float] = []
    with FakeGateway(server.file, server.key, script()) as gateway:
        channel = Channel(gateway.url, trusted.pem, pauses.append)
        with pytest.raises(WrongGateway):
            channel.ask_packet(bytes(32))
        with pytest.raises(WrongGateway):
            channel.send_failure("internal_error")
    assert gateway.calls == []
    assert pauses == [], "a wrong certificate has no new try"
    assert gateway.handshakes + gateway.failed_handshakes == 2
    return gateway


def test_another_unit_gets_nothing(unit: Certificate, other_unit: Certificate) -> None:
    gateway = assert_nothing_is_sent(server=other_unit, trusted=unit)

    assert gateway.failed_handshakes == 2


def test_another_host_name_gets_nothing(certificates: Path) -> None:
    other = certificate(certificates, "host", "-addext", "subjectAltName=DNS:TEST-host")

    assert_nothing_is_sent(server=other, trusted=other)


def test_a_certificate_that_the_unit_signed_gets_nothing(
    certificates: Path, unit: Certificate
) -> None:
    signer = ["-CA", str(unit.file), "-CAkey", str(unit.key)]
    signed = certificate(certificates, "signed", "-addext", "subjectAltName=DNS:localhost", *signer)

    gateway = assert_nothing_is_sent(server=signed, trusted=unit)

    # OpenSSL takes it, so only the comparison of the whole certificate stops the call.
    assert gateway.handshakes == 2


def test_a_certificate_without_a_mark_for_a_ca_is_good(certificates: Path) -> None:
    """The one of keytool has no such mark. tests/test_real_gateway.py uses a real one."""
    names = ["-addext", "subjectAltName=DNS:localhost", "-addext", "basicConstraints=CA:FALSE"]
    leaf = certificate(certificates, "leaf", *names)

    with FakeGateway(leaf.file, leaf.key, script(Reply(204))) as gateway:
        Channel(gateway.url, leaf.pem).send_failure("internal_error")

    assert gateway.lines == [RESULT]


@pytest.mark.parametrize(
    "url",
    [
        "http://gateway:8443",
        "https://gateway:8443/",
        "https://gateway:8443/path",
        "https://user@gateway:8443",
        "https://gateway:8443?a=b",
        "https://gateway:8443\n",
        "gateway:8443",
        "",
    ],
)
def test_another_address_is_refused(unit: Certificate, url: str) -> None:
    with pytest.raises(ValueError, match="address"):
        Channel(url, unit.pem)


def test_another_text_than_one_certificate_is_refused(
    unit: Certificate, other_unit: Certificate
) -> None:
    for wrong in ("", "TEST", unit.pem + other_unit.pem):
        with pytest.raises((ValueError, ssl.SSLError)):
            Channel("https://gateway:8443", wrong)


# --- The calls


def test_the_calls_have_the_form_of_the_specification(start: Start, unit: Certificate) -> None:
    service = Service(packet(), {1: b"TEST-input"})
    gateway = start(service)
    channel = Channel(gateway.url, unit.pem)

    answer = channel.ask_packet(bytes(range(32)))
    assert str(answer.job_id) == service.packet["jobId"]
    assert channel.get_input(1, 10, read_all) == b"TEST-input"
    channel.put_output(1, io.BytesIO(b"TEST-output"), 11)
    channel.send_result(b"TEST-result", 1)

    key, one_input, output, result = gateway.calls
    assert key.line == "POST /job/v1/key"
    assert key.body == b'{"publicKey": "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8"}'
    assert (one_input.line, one_input.body) == (INPUT, b"")
    assert (output.line, output.body) == ("PUT /job/v1/outputs/1", b"TEST-output")
    assert (result.line, result.body) == (RESULT, b"TEST-result")
    assert result.headers["X-Docvault-End"] == "ok"
    assert result.headers["X-Docvault-Outputs"] == "1"
    for call in gateway.calls:
        assert "Transfer-Encoding" not in call.headers
        assert call.headers.get("Content-Length", "0") == str(len(call.body))


def test_a_failure_has_only_its_code(start: Start, unit: Certificate) -> None:
    gateway = start(script(Reply(204)))

    Channel(gateway.url, unit.pem).send_failure("job_timeout")

    (call,) = gateway.calls
    assert (call.line, call.body) == (RESULT, b"")
    assert call.headers["X-Docvault-End"] == "job_timeout"
    assert "X-Docvault-Outputs" not in call.headers


def test_a_call_is_tried_again_with_the_pauses_of_the_specification(
    start: Start, unit: Certificate
) -> None:
    pauses: list[float] = []
    busy = problem(503, "service_unavailable")
    gateway = start(script(busy, None, *[busy] * 7, Reply(200, b"TEST")))

    text = Channel(gateway.url, unit.pem, pauses.append).get_input(1, 4, read_all)

    assert text == b"TEST"
    assert pauses == [1, 2, 4, 8, 16, 30, 30, 30, 30]
    assert gateway.lines == [INPUT] * 10


def test_a_cut_input_starts_again(start: Start, unit: Certificate) -> None:
    whole = content(300_000)
    gateway = start(
        script(Reply(200, whole, cut=1), Reply(200, whole, cut=300_000), Reply(200, whole))
    )
    begun = []

    def use(source: Readable) -> bytes:
        begun.append(1)
        return source.read()

    assert Channel(gateway.url, unit.pem, no_pause).get_input(1, len(whole), use) == whole
    assert len(begun) == 3


def test_an_output_is_sent_again_from_its_start(start: Start, unit: Certificate) -> None:
    gateway = start(script(None, Reply(204)))

    Channel(gateway.url, unit.pem, no_pause).put_output(41, io.BytesIO(b"TEST-output"), 11)

    assert [call.body for call in gateway.calls] == [b"TEST-output"] * 2


LARGE = 40_000_000


def test_a_busy_answer_before_the_end_of_a_large_output(start: Start, unit: Certificate) -> None:
    """The output is sent again as a whole. The tests of 413 below prove that the answer is read."""
    pauses: list[float] = []
    gateway = start(script(*[problem(503, "service_unavailable")] * 3, Reply(204)))
    gateway.reads_bodies = False

    def pause(seconds: float) -> None:
        pauses.append(seconds)
        gateway.reads_bodies = len(pauses) == 3

    channel = Channel(gateway.url, unit.pem, pause)
    channel.put_output(1, io.BytesIO(bytes(LARGE)), LARGE)

    assert pauses == [1, 2, 4]
    assert [len(call.body) for call in gateway.calls] == [0, 0, 0, LARGE]


@pytest.mark.parametrize(
    "send",
    [
        lambda channel: channel.put_output(1, io.BytesIO(bytes(LARGE)), LARGE),
        lambda channel: channel.send_result(bytes(LARGE), 0),
    ],
    ids=["output", "result"],
)
def test_a_refusal_before_the_end_of_a_large_body(
    start: Start, unit: Certificate, send: Callable[[Channel], None]
) -> None:
    gateway = start(lambda call: problem(413, "file_too_large"))
    gateway.reads_bodies = False
    channel = Channel(gateway.url, unit.pem, no_pause)

    with pytest.raises(Refused) as refused:
        send(channel)

    # The body of such an answer can be lost at the closing, so only the status is sure.
    assert refused.value.status == 413
    assert len(gateway.calls) == 1


def test_a_fault_of_the_own_disk_is_no_lost_connection(start: Start, unit: Certificate) -> None:
    gateway = start(script(Reply(200, b"TEST")))

    def use(source: Readable) -> None:
        source.read()
        raise OSError("TEST-disk")

    with pytest.raises(OSError, match="TEST-disk"):
        Channel(gateway.url, unit.pem, no_pause).get_input(1, 4, use)
    assert gateway.lines == [INPUT]


@pytest.mark.parametrize("status", [400, 401, 403, 404, 409, 413, 423, 500, 502, 302])
def test_another_status_has_no_new_try(start: Start, unit: Certificate, status: int) -> None:
    gateway = start(script(problem(status, "TEST_code")))

    with pytest.raises(Refused) as refused:
        Channel(gateway.url, unit.pem, no_pause).ask_packet(bytes(32))

    assert (refused.value.status, refused.value.code) == (status, "TEST_code")
    assert len(gateway.calls) == 1


def test_no_redirect_is_followed(start: Start, unit: Certificate) -> None:
    gateway = start(script(Reply(307, headers={"Location": "/job/v1/inputs/2"})))

    with pytest.raises(Refused):
        Channel(gateway.url, unit.pem, no_pause).get_input(1, 4, read_all)
    assert gateway.lines == [INPUT]


# --- The end


def test_a_second_result_is_good_only_after_a_first_one(start: Start, unit: Certificate) -> None:
    there = problem(409, "result_exists")
    after_a_lost_answer = start(script(None, there))
    Channel(after_a_lost_answer.url, unit.pem, no_pause).send_result(b"TEST", 0)

    at_once = start(script(there))
    with pytest.raises(Refused):
        Channel(at_once.url, unit.pem, no_pause).send_result(b"TEST", 0)


def test_the_sandbox_ends_without_its_gateway(
    unit: Certificate, monkeypatch: pytest.MonkeyPatch
) -> None:
    with socket.create_server(("127.0.0.1", 0)) as listener:
        port = listener.getsockname()[1]
    clock = Clock()
    monkeypatch.setattr(time, "monotonic", clock.now)

    with pytest.raises(GatewayGone):
        Channel(f"https://localhost:{port}", unit.pem, clock.pause).ask_packet(bytes(32))

    assert WITHOUT_GATEWAY <= clock.seconds < WITHOUT_GATEWAY + 30


def test_a_busy_service_is_no_missing_gateway(
    start: Start, unit: Certificate, monkeypatch: pytest.MonkeyPatch
) -> None:
    clock = Clock()
    monkeypatch.setattr(time, "monotonic", clock.now)
    busy = problem(503, "service_unavailable")
    gateway = start(script(*[busy] * 10, Reply(204)))

    Channel(gateway.url, unit.pem, clock.pause).send_failure("internal_error")

    assert clock.seconds > WITHOUT_GATEWAY


def test_a_connection_that_breaks_is_no_missing_gateway(
    start: Start, unit: Certificate, monkeypatch: pytest.MonkeyPatch
) -> None:
    clock = Clock()
    monkeypatch.setattr(time, "monotonic", clock.now)
    gateway = start(script(*[None] * 10, Reply(204)))

    Channel(gateway.url, unit.pem, clock.pause).send_failure("internal_error")

    assert clock.seconds > WITHOUT_GATEWAY


@pytest.mark.parametrize("answer", [problem(503, "service_unavailable"), None])
def test_a_connection_starts_the_time_without_a_gateway_again(
    start: Start, unit: Certificate, monkeypatch: pytest.MonkeyPatch, answer: Reply | None
) -> None:
    """Not reached for 91 s, then one connection, then not reached for 90 s."""
    clock = Clock()
    monkeypatch.setattr(time, "monotonic", clock.now)
    gateway = start(script(answer, Reply(204)))
    channel = Channel(gateway.url, unit.pem, clock.pause)
    connect, tries = channel._connect, []

    def sometimes(connection: HTTPSConnection) -> None:
        tries.append(clock.seconds)
        if len(tries) not in (8, 12):
            raise _NotReached
        connect(connection)

    monkeypatch.setattr(channel, "_connect", sometimes)
    channel.send_failure("internal_error")

    assert tries == [0, 1, 3, 7, 15, 31, 61, 91, 121, 151, 181, 211]


class Clock:
    def __init__(self) -> None:
        self.seconds = 0.0

    def now(self) -> float:
        return self.seconds

    def pause(self, seconds: float) -> None:
        self.seconds += seconds


# --- Bad answers


@pytest.mark.parametrize(
    "body",
    [
        b"",
        b"[]",
        b"TEST",
        b"{}",
        b'{"jobId":1,"attempt":1,"vaultId":1,"sealedPacket":""}',
        b'{"jobId":"00000000-0000-4000-8000-000000000001","attempt":true,'
        b'"vaultId":"00000000-0000-4000-8000-000000000001","sealedPacket":""}',
        b'{"jobId":"00000000-0000-4000-8000-000000000001","attempt":1,'
        b'"vaultId":"00000000-0000-4000-8000-000000000001","sealedPacket":"*"}',
        b'{"jobId":"00000000-0000-4000-8000-000000000001","attempt":1,'
        b'"vaultId":"00000000-0000-4000-8000-000000000001","sealedPacket":"","TEST":1}',
    ],
)
def test_another_answer_to_the_key_is_refused(start: Start, unit: Certificate, body: bytes) -> None:
    gateway = start(script(Reply(200, body)))

    with pytest.raises(BadAnswer):
        Channel(gateway.url, unit.pem, no_pause).ask_packet(bytes(32))


def test_an_answer_that_is_too_large_is_not_read(start: Start, unit: Certificate) -> None:
    gateway = start(script(Reply(200, b"", headers={"Content-Length": "6291457"})))

    with pytest.raises(BadAnswer, match="too large"):
        Channel(gateway.url, unit.pem, no_pause).ask_packet(bytes(32))


@pytest.mark.parametrize(
    ("length", "fault"), [("5", WrongSize), ("3", WrongSize), ("TEST", BadAnswer), ("", BadAnswer)]
)
def test_an_input_of_another_size_is_refused(
    start: Start, unit: Certificate, length: str, fault: type[Exception]
) -> None:
    gateway = start(script(Reply(200, b"TEST", headers={"Content-Length": length})))

    with pytest.raises(fault):
        Channel(gateway.url, unit.pem, no_pause).get_input(1, 4, read_all)
