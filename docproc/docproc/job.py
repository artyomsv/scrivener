"""One attempt of one job: packet, inputs, work, outputs, result (part 04, section 20.3)."""

import hashlib
import io
import json
import signal
from collections.abc import Callable, Iterator, Mapping
from contextlib import contextmanager
from dataclasses import dataclass, field
from pathlib import Path
from types import FrameType
from typing import Any

from docproc import crypto, padding
from docproc.channel import Channel, GatewayGone, Refused, WrongGateway, WrongSize
from docproc.contract import Contract
from docproc.packet import Input, Packet, PacketInvalid, forget, read_packet

# The job token works for 5 minutes before its first use (L34).
WAIT_FOR_PACKET = 300
# The work stops so long before the deadline, and the failure code can still arrive.
TIME_TO_REPORT = 30
# The job token does not work, another attempt runs, or the vault is locked. The service knows why.
ATTEMPT_OVER = (401, 409, 423)
# Locked, with the padding (L44).
MAX_RESULT_BODY = 16 * 1024 * 1024


class JobFailed(Exception):
    """Ends the job with a failure code of part 04, section 8.4. The code holds no content."""

    def __init__(self, code: str) -> None:
        super().__init__(code)
        self.code = code


class TimeOver(BaseException):
    """Not an "Exception", so that no parser and no library takes it for a fault of a file."""


@dataclass(frozen=True)
class Result:
    """What a worker found out. "tool" and "body" have the form of the result schema."""

    tool: Mapping[str, Any]
    body: Mapping[str, Any] = field(repr=False)


# Sends one output: its kind, its page and its readable bytes.
type Send = Callable[[str, int, bytes], None]
# Gets the packet without its inputs open, and the path of each input by its number.
type Worker = Callable[[Packet, Mapping[int, Path], Send], Result]


@contextmanager
def time_limit(seconds: int) -> Iterator[None]:
    """Raises TimeOver in the block. It works only in the main thread, and not in another limit.

    A library can swallow it or turn it into its own fault. So it comes again each second, and a
    fault after the end of the time counts as the end of the time.
    """
    over = False

    def stop(number: int, frame: FrameType | None) -> None:
        nonlocal over
        del number, frame
        over = True
        raise TimeOver

    if seconds <= 0:
        raise TimeOver
    before = signal.signal(signal.SIGALRM, stop)
    signal.setitimer(signal.ITIMER_REAL, seconds, 1)
    try:
        yield
    except Exception as error:
        if over:
            raise TimeOver from error
        raise
    finally:
        signal.setitimer(signal.ITIMER_REAL, 0)
        signal.signal(signal.SIGALRM, before)


class Outputs:
    """Locks each output and sends it at once, so that the memory stays small."""

    def __init__(self, packet: Packet, channel: Channel) -> None:
        self._packet = packet
        self._channel = channel
        self._bytes = 0
        self.rows: list[dict[str, Any]] = []

    def send(self, kind: str, page: int, content: bytes) -> None:
        number = len(self.rows) + 1
        self._bytes += len(content)
        limits = self._packet.limits
        if number > limits.max_outputs or self._bytes > limits.max_output_bytes:
            raise JobFailed("internal_error")
        framed = padding.wrap(content)
        locked = io.BytesIO()
        context = _result_context(self._packet, number)
        crypto.lock_stream(self._packet.output_key, io.BytesIO(framed), locked, context)
        self._channel.put_output(number, locked, crypto.stream_size(len(framed)))
        self.rows.append(
            {
                "number": number,
                "kind": kind,
                "page": page,
                "sizeBytes": len(content),
                "sha256": hashlib.sha256(content).hexdigest(),
            }
        )


class Job:
    def __init__(
        self, channel: Channel, contract: Contract, folder: Path, workers: Mapping[str, Worker]
    ) -> None:
        self._channel = channel
        self._contract = contract
        self._folder = folder
        self._workers = workers

    def run(self) -> None:
        """Returns when a result or a failure code arrived. Else it raises."""
        try:
            with time_limit(WAIT_FOR_PACKET):
                packet = self._packet()
            self._work(packet)
        except JobFailed as failed:
            self._report(failed.code)
        except PacketInvalid:
            self._report("packet_invalid")
        except TimeOver:
            self._report("job_timeout")
        except (WrongGateway, GatewayGone):
            raise
        except Exception as error:
            if isinstance(error, Refused) and error.status in ATTEMPT_OVER:
                raise
            self._report("internal_error")

    def _report(self, code: str) -> None:
        with time_limit(TIME_TO_REPORT):
            self._channel.send_failure(code)

    def _packet(self) -> Packet:
        pair = crypto.new_key_pair()
        answer = self._channel.ask_packet(pair.public)
        # The pod UID is empty until the gate step brings the proof of the pod.
        context = crypto.JobPacketContext(answer.vault_id, answer.job_id, answer.attempt, "")
        try:
            text = crypto.unseal(pair, answer.sealed_packet, context)
        except crypto.NotOpened as error:
            raise PacketInvalid("The packet does not open") from error
        return read_packet(text, answer, self._contract)

    def _work(self, packet: Packet) -> None:
        with time_limit(packet.deadline_seconds - TIME_TO_REPORT):
            worker = self._workers.get(packet.type)
            if worker is None:
                raise JobFailed("internal_error")
            files = {one.number: self._open(packet, one) for one in packet.inputs}
            outputs = Outputs(packet, self._channel)
            result = worker(packet, files, outputs.send)
            forget(packet.output_key)
            locked = self._lock_result(packet, result, outputs.rows)
            forget(packet.result_key)
            self._channel.send_result(locked, len(outputs.rows))

    def _open(self, packet: Packet, one: Input) -> Path:
        path = self._folder / str(one.number)
        framed = padding.frame_size(one.size)

        def use(locked: crypto.Readable) -> None:
            with path.open("wb") as file:
                content = _Hashed(file)
                frame = padding.Unwrapped(content, one.size)
                crypto.open_stream(one.key, locked, frame, one.context)
                frame.finish()
            if one.sha256 not in (None, content.hash.hexdigest()):
                raise padding.WrongFrame

        try:
            self._channel.get_input(one.number, crypto.stream_size(framed), use)
        except (crypto.NotOpened, padding.WrongFrame, WrongSize) as error:
            path.unlink(missing_ok=True)
            code = "file_damaged" if packet.type == "SCAN" else "packet_invalid"
            raise JobFailed(code) from error
        finally:
            forget(one.key)
        return path

    def _lock_result(self, packet: Packet, result: Result, rows: list[dict[str, Any]]) -> bytes:
        value = {
            "contract": 1,
            "jobId": str(packet.job_id),
            "attempt": packet.attempt,
            "type": packet.type,
            "tool": dict(result.tool),
            "outputs": rows,
            "body": dict(result.body),
        }
        text = json.dumps(value, ensure_ascii=False, allow_nan=False).encode()
        if len(text) > packet.limits.max_result_bytes or self._contract.faults(
            "result.schema.json", value
        ):
            raise JobFailed("internal_error")
        context = _result_context(packet, 0)
        locked = crypto.lock(packet.result_key, padding.wrap(text), context)
        if len(locked) > MAX_RESULT_BODY:
            raise JobFailed("internal_error")
        return locked


class _Hashed:
    """Writes to a file and makes the hash of the same bytes."""

    def __init__(self, target: crypto.Writable) -> None:
        self._target = target
        self.hash = hashlib.sha256()

    def write(self, data: bytes, /) -> None:
        self.hash.update(data)
        self._target.write(data)


def _result_context(packet: Packet, number: int) -> crypto.ResultContext:
    return crypto.ResultContext(packet.vault_id, packet.job_id, packet.attempt, packet.type, number)
