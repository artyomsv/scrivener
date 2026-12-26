"""Made values for the tests. Nothing here is a real document or a real key."""

import base64
import hashlib
import json
import subprocess
from dataclasses import dataclass
from pathlib import Path
from typing import Any
from uuid import UUID

from docproc import crypto, padding

# Numbers that a test found. The log of each run shows them, also of a green one (conftest.py).
MEASURED: list[str] = []

ROOT = Path(__file__).parents[2]
SCHEMAS = ROOT / "job-contract" / "src" / "main" / "resources" / "contract" / "v1"
SAMPLES = ROOT / "job-contract" / "src" / "test" / "resources" / "samples"

VAULT_ID = UUID("00000000-0000-4000-8000-000000000001")
JOB_ID = UUID("00000000-0000-4000-8000-000000000004")
OBJECT_ID = UUID("00000000-0000-4000-8000-000000000003")
CONTENT = crypto.ContentContext(VAULT_ID, "stored_object", OBJECT_ID, "content", 1)


def content(size: int) -> bytes:
    """Counting bytes with a step at each part, so that two parts are never the same."""
    block = b"".join(number.to_bytes(4, "big") for number in range(size // 4 + 1))
    return block[:size]


def key(first: int) -> bytes:
    return bytes(range(first, first + crypto.KEY_SIZE))


def text_of(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


DATA_KEY, RESULT_KEY, OUTPUT_KEY = key(0x60), key(0x80), key(0xA0)


def packet(kind: str = "OCR", file: bytes = b"TEST-file", **changes: Any) -> dict[str, Any]:
    """The good sample of the job contract with our keys and this one file."""
    name = f"packet-{kind.lower()}-good.json"
    value: dict[str, Any] = json.loads((SAMPLES / name).read_text(encoding="utf-8"))
    value |= {
        "jobId": str(JOB_ID),
        "vaultId": str(VAULT_ID),
        "resultKey": text_of(RESULT_KEY),
        "outputKey": text_of(OUTPUT_KEY),
    }
    value["inputs"][0] |= {
        "dataKey": text_of(DATA_KEY),
        "recordId": str(OBJECT_ID),
        "sizeBytes": len(file),
        "sha256": hashlib.sha256(file).hexdigest(),
    }
    return value | changes


def ocr_result() -> dict[str, Any]:
    value: dict[str, Any] = json.loads((SAMPLES / "result-ocr-good.json").read_text("utf-8"))
    return value


def locked_file(file: bytes) -> bytes:
    """The file as the service keeps it: with its padding, and locked as a stream."""
    return lock_stream(DATA_KEY, padding.wrap(file), CONTENT)


def lock_stream(stream_key: bytes, data: bytes, context: crypto.LockContext) -> bytes:
    target = Bytes()
    crypto.lock_stream(stream_key, Bytes(data), target, context)
    return bytes(target.data)


def open_stream(stream_key: bytes, envelope: bytes, context: crypto.LockContext) -> bytes:
    target = Bytes()
    size = crypto.open_stream(stream_key, Bytes(envelope), target, context)
    assert size == len(target.data)
    return bytes(target.data)


def unwrap(frame: bytes, size: int) -> bytes:
    target = Bytes()
    unwrapped = padding.Unwrapped(target, size)
    unwrapped.write(frame)
    unwrapped.finish()
    return bytes(target.data)


class Bytes:
    """Bytes in memory. It can fail after some of them."""

    def __init__(self, data: bytes = b"", fails_after: int | None = None) -> None:
        self.data = bytearray(data)
        self._at = 0
        self._fails_after = fails_after

    def read(self, size: int = -1, /) -> bytes:
        end = len(self.data) if size < 0 else self._at + size
        if self._fails_after is not None:
            if self._at >= self._fails_after:
                raise OSError("TEST-fault")
            end = min(end, self._fails_after)
        piece = bytes(self.data[self._at : end])
        self._at += len(piece)
        return piece

    def write(self, piece: bytes, /) -> int:
        if self._fails_after is not None and len(self.data) + len(piece) > self._fails_after:
            raise OSError("TEST-fault")
        self.data += piece
        return len(piece)


@dataclass(frozen=True)
class Certificate:
    file: Path
    key: Path

    @property
    def pem(self) -> str:
        return self.file.read_text(encoding="ascii")


def certificate(folder: Path, name: str, *more: str) -> Certificate:
    """A self-signed certificate for "localhost", or for another host with a text in "more"."""
    made = Certificate(folder / f"{name}.crt", folder / f"{name}.key")
    host = more or ("-addext", "subjectAltName=DNS:localhost")
    command = ["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:P-256"]
    command += ["-noenc", "-days", "2", "-subj", "/CN=gateway", *host]
    command += ["-keyout", str(made.key), "-out", str(made.file)]
    subprocess.run(command, check=True, capture_output=True, timeout=60)
    return made
