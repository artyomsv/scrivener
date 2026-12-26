"""T-SBX-12: one attempt from the key to the end, with a small worker instead of the real ones."""

import json
import signal
import time
from collections.abc import Callable, Mapping
from contextlib import suppress
from pathlib import Path
from typing import Any

import pytest

from docproc import crypto, job
from docproc.channel import Channel, Refused, WrongGateway
from docproc.contract import Contract
from docproc.job import Job, JobFailed, Result, Send, TimeOver, Worker, time_limit
from docproc.packet import Packet
from tests.fake_gateway import FakeGateway, Reply, Service, problem
from tests.samples import (
    JOB_ID,
    OUTPUT_KEY,
    RESULT_KEY,
    VAULT_ID,
    Certificate,
    content,
    locked_file,
    ocr_result,
    open_stream,
    packet,
    unwrap,
)

FILE = content(3_000_000)
RESULT = "POST /job/v1/result"

type Run = Callable[..., Path]


def ocr(given: Packet, files: Mapping[int, Path], send: Send) -> Result:
    """Gives the file back as its two outputs."""
    del given
    send("PAGE_TEXT", 1, b"TEST-text")
    send("PAGE_IMAGE", 1, files[1].read_bytes())
    good = ocr_result()
    good["body"]["lastPage"] = 1
    return Result(good["tool"], good["body"])


@pytest.fixture
def run(tmp_path: Path, contract: Contract, unit: Certificate) -> Run:
    def begin(service: Service, worker: Worker = ocr) -> Path:
        with FakeGateway(unit.file, unit.key, service) as gateway:
            channel = Channel(gateway.url, unit.pem, lambda seconds: None)
            workers = {"OCR": worker, "SCAN": worker}
            Job(channel, contract, tmp_path, workers).run()
        return tmp_path

    return begin


def result_of(service: Service, kind: str = "OCR") -> dict[str, Any]:
    assert service.end is not None
    context = crypto.ResultContext(VAULT_ID, JOB_ID, 1, kind, 0)
    frame = crypto.open_locked(RESULT_KEY, service.end.body, context)
    value: dict[str, Any] = json.loads(unwrap(frame, int.from_bytes(frame[:8], "big")))
    return value


def end_of(service: Service) -> str:
    assert service.end is not None
    return service.end.headers["X-Docvault-End"]


@pytest.mark.covers("NFR-22")
def test_a_whole_job(run: Run, contract: Contract) -> None:
    service = Service(packet(file=FILE), {1: locked_file(FILE)})

    folder = run(service)

    assert end_of(service) == "ok"
    value = result_of(service)
    assert contract.faults("result.schema.json", value) == set()
    assert (value["jobId"], value["attempt"], value["type"]) == (str(JOB_ID), 1, "OCR")
    assert [(one["number"], one["kind"], one["sizeBytes"]) for one in value["outputs"]] == [
        (1, "PAGE_TEXT", 9),
        (2, "PAGE_IMAGE", len(FILE)),
    ]
    for number, text in ((1, b"TEST-text"), (2, FILE)):
        context = crypto.ResultContext(VAULT_ID, JOB_ID, 1, "OCR", number)
        frame = open_stream(OUTPUT_KEY, service.outputs[number], context)
        assert unwrap(frame, len(text)) == text
    assert (folder / "1").read_bytes() == FILE


def test_the_job_goes_on_after_lost_answers(run: Run) -> None:
    file = locked_file(FILE)
    service = Service(packet(file=FILE), {1: file})
    busy = problem(503, "service_unavailable")
    service.faults = {
        "POST /job/v1/key": [None, busy],
        "GET /job/v1/inputs/1": [Reply(200, file, cut=2_000_000), busy],
        "PUT /job/v1/outputs/2": [None],
        RESULT: [None],
    }

    run(service)

    assert end_of(service) == "ok"
    assert len(result_of(service)["outputs"]) == 2


def test_a_type_without_a_worker_fails_before_it_reads_the_file(
    tmp_path: Path, contract: Contract, unit: Certificate
) -> None:
    service = Service(packet(), {})
    with FakeGateway(unit.file, unit.key, service) as gateway:
        Job(Channel(gateway.url, unit.pem), contract, tmp_path, {}).run()

    assert end_of(service) == "internal_error"
    assert gateway.lines == ["POST /job/v1/key", RESULT]


@pytest.mark.parametrize(("kind", "code"), [("SCAN", "file_damaged"), ("OCR", "packet_invalid")])
@pytest.mark.parametrize("fault", ["byte", "key", "size", "hash", "cut", "longer"])
def test_an_input_that_does_not_open(run: Run, kind: str, code: str, fault: str) -> None:
    value, file = packet(kind, b"TEST-file"), bytearray(locked_file(b"TEST-file"))
    if fault == "byte":
        file[-1] ^= 1
    if fault == "key":
        value["inputs"][0]["dataKey"] = "A" * 43
    if fault == "size":
        value["inputs"][0]["sizeBytes"] = 8
    if fault == "hash":
        value["inputs"][0]["sha256"] = "0" * 64
    if fault == "cut":
        del file[-1]
    if fault == "longer":
        file += b"\0"
    service = Service(value, {1: bytes(file)})

    folder = run(service, worker_that_must_not_run)

    assert end_of(service) == code
    assert list(folder.iterdir()) == []


def worker_that_must_not_run(given: Packet, files: Mapping[int, Path], send: Send) -> Result:
    raise AssertionError((given, files, send))


def test_a_packet_that_does_not_open(run: Run) -> None:
    class Other(Service):
        def _answer(self, public_key: str) -> bytes:
            answer = json.loads(super()._answer(public_key))
            return json.dumps(answer | {"attempt": 2}).encode()

    service = Other(packet(), {})

    run(service, worker_that_must_not_run)

    assert end_of(service) == "packet_invalid"


def test_a_packet_with_a_fault(run: Run) -> None:
    service = Service(packet(TEST=1), {})

    run(service, worker_that_must_not_run)

    assert end_of(service) == "packet_invalid"


def failing(fault: Exception) -> Worker:
    def work(given: Packet, files: Mapping[int, Path], send: Send) -> Result:
        del given, files, send
        raise fault

    return work


@pytest.mark.parametrize(
    ("fault", "code"),
    [
        (JobFailed("ocr_failed"), "ocr_failed"),
        (RuntimeError("CANARY-text"), "internal_error"),
        (MemoryError(), "internal_error"),
    ],
)
def test_a_worker_that_fails(run: Run, fault: Exception, code: str) -> None:
    service = Service(packet(), {1: locked_file(b"TEST-file")})

    run(service, failing(fault))

    assert service.end is not None
    assert (end_of(service), service.end.body) == (code, b"")
    assert "CANARY" not in str(service.end.headers)


@pytest.mark.parametrize("fault", ["body", "too many", "too large", "large result"])
def test_a_result_outside_of_its_rules_is_not_sent(run: Run, fault: str) -> None:
    value = packet()
    if fault == "too many":
        value["limits"]["maxOutputs"] = 1
    if fault == "too large":
        value["limits"]["maxOutputBytes"] = 10
    if fault == "large result":
        value["limits"]["maxResultBytes"] = 100

    def work(given: Packet, files: Mapping[int, Path], send: Send) -> Result:
        good = ocr(given, files, send)
        return Result(good.tool, {**good.body, "TEST": 1}) if fault == "body" else good

    service = Service(value, {1: locked_file(b"TEST-file")})
    run(service, work)

    assert end_of(service) == "internal_error"


# --- Time


def sleeping(given: Packet, files: Mapping[int, Path], send: Send) -> Result:
    del given, files, send
    try:
        time.sleep(30)
    except Exception as error:  # As a parser does it. The end of the time must not stop here.
        raise AssertionError from error
    raise AssertionError("The time limit did not work")


def test_the_time_ends_before_the_deadline(run: Run) -> None:
    service = Service(packet(deadlineSeconds=31), {1: locked_file(b"TEST-file")})

    run(service, sleeping)

    assert end_of(service) == "job_timeout"


def test_a_library_cannot_swallow_the_end_of_the_time() -> None:
    def swallowing() -> None:
        with suppress(TimeOver):
            time.sleep(30)
        time.sleep(30)

    begin = time.monotonic()
    with pytest.raises(TimeOver), time_limit(1):
        swallowing()
    assert time.monotonic() - begin < 10


def test_a_fault_after_the_end_of_the_time_is_the_end_of_the_time() -> None:
    def turning() -> None:
        try:
            time.sleep(30)
        except TimeOver as over:
            raise ValueError from over

    with pytest.raises(TimeOver), time_limit(1):
        turning()


def test_a_packet_without_time_left(run: Run) -> None:
    service = Service(packet(deadlineSeconds=30), {})

    run(service, worker_that_must_not_run)

    assert end_of(service) == "job_timeout"


def test_the_wait_for_the_packet_ends(
    tmp_path: Path, contract: Contract, unit: Certificate, monkeypatch: pytest.MonkeyPatch
) -> None:
    """With the real pauses, so the time ends in the first one and not in an open connection."""
    monkeypatch.setattr(job, "WAIT_FOR_PACKET", 1)
    service = Service(packet(), {})
    service.faults = {"POST /job/v1/key": [problem(503, "service_unavailable")] * 3}

    with FakeGateway(unit.file, unit.key, service) as gateway:
        Job(Channel(gateway.url, unit.pem), contract, tmp_path, {}).run()

    assert end_of(service) == "job_timeout"


def test_a_time_limit_leaves_nothing_behind() -> None:
    before = signal.getsignal(signal.SIGALRM)

    with time_limit(60):
        assert signal.getitimer(signal.ITIMER_REAL)[0] > 0

    assert signal.getitimer(signal.ITIMER_REAL)[0] == 0
    assert signal.getsignal(signal.SIGALRM) == before
    with pytest.raises(TimeOver), time_limit(0):
        raise AssertionError


# --- Nobody can be told


@pytest.mark.parametrize("status", [401, 409, 423])
def test_an_attempt_that_is_over_gets_no_failure_code(run: Run, status: int) -> None:
    """The service knows more: for example, a locked vault costs no try."""
    service = Service(packet(), {})
    service.faults = {"POST /job/v1/key": [problem(status, "TEST_code")]}

    with pytest.raises(Refused):
        run(service)

    assert service.end is None


def test_a_wrong_gateway_gets_no_failure_code(
    tmp_path: Path, contract: Contract, unit: Certificate, other_unit: Certificate
) -> None:
    service = Service(packet(), {})
    with (
        FakeGateway(other_unit.file, other_unit.key, service) as gateway,
        pytest.raises(WrongGateway),
    ):
        Job(Channel(gateway.url, unit.pem), contract, tmp_path, {}).run()

    assert gateway.calls == []


def test_each_key_is_overwritten(run: Run) -> None:
    seen: list[Packet] = []

    def work(given: Packet, files: Mapping[int, Path], send: Send) -> Result:
        seen.append(given)
        assert given.inputs[0].key == bytes(32), "the worker starts after the inputs are open"
        return ocr(given, files, send)

    run(Service(packet(), {1: locked_file(b"TEST-file")}), work)

    (given,) = seen
    assert given.output_key == given.result_key == bytes(32)
