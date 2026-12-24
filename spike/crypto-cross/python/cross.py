"""Python side of the cross test, E02-10. The Java side is java/Cross.java; both have the same steps.

keys <own>                  makes the key pair of this side
make <own> <other>          seals and locks all sizes for the other side
check <own> <other>         opens what the other side made, then changes it
vectors <spec> <rfc> <out>  fixed values of part 01, section 21, and RFC 9180
"""

import hashlib
import hmac
import io
import json
import platform
import re
import statistics
import sys
import time
import uuid
from importlib.metadata import version
from pathlib import Path

import tink
from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey, X25519PublicKey
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

import suite1
from suite1 import FIRST_PART, NEXT_PART, KeyPair, NotOpened, enc

SIZES = {
    "0-bytes": 0,
    "1-byte": 1,
    "1-part": FIRST_PART,
    "1-part-and-1-byte": FIRST_PART + 1,
    "3-parts": FIRST_PART + 2 * NEXT_PART,
    "1-MiB": 1 << 20,
    "1-MiB-and-1-byte": (1 << 20) + 1,
    "3-MiB": 3 << 20,
}
ONE = b"\x01"
INT_ONE = (1).to_bytes(4, "big")


def _id(number: int) -> bytes:
    return uuid.UUID(f"00000000-0000-4000-8000-{number:012d}").bytes


VAULT, METHOD, RECORD, JOB = (_id(number) for number in (1, 2, 3, 4))
VAULT_BYTES = bytes(range(0x40, 0x60))
DATA_BYTES = bytes(range(0x60, 0x80))
RESULT_SECRET = bytes(range(0xC0, 0xE0))


def hkdf_extract(salt: bytes, data: bytes) -> bytes:
    return hmac.digest(salt or bytes(32), data, "sha256")


def hkdf_expand(key: bytes, info: bytes, length: int) -> bytes:
    out = block = b""
    while len(out) < length:
        block = hmac.digest(key, block + info + bytes([len(out) // 32 + 1]), "sha256")
        out += block
    return out[:length]


def _answer_bytes(use: bytes) -> bytes:
    info = enc(b"docvault/v1/result-key", JOB, INT_ONE, use)
    return hkdf_expand(hkdf_extract(b"", RESULT_SECRET), info, 32)


def _lock_fields(label: bytes, record_type: bytes, record: bytes, part: bytes, *more: bytes):
    return [b"docvault/v1/lock/" + label, ONE, ONE, VAULT, record_type, record, part, *more]


PACKET = [b"docvault/v1/seal/job-packet", ONE, ONE, VAULT, JOB, INT_ONE, b"TEST-pod"]
INPUT = _lock_fields(b"content", b"stored_object", RECORD, b"content", INT_ONE)
RESULT = _lock_fields(b"result", b"job_result", JOB, b"result", INT_ONE, b"OCR", bytes(4))
OUTPUT = _lock_fields(b"result", b"job_result", JOB, b"result", INT_ONE, b"OCR", INT_ONE)


def content(size: int) -> bytes:
    """Each place has another text, so swapped bytes are seen."""
    return b"".join(b"TEST-%09d;" % number for number in range(size // 15 + 1))[:size]


def lock_stream(key: bytes, text: bytes, check_data: bytes) -> bytes:
    target = io.BytesIO()
    suite1.lock_stream(key, io.BytesIO(text), target, check_data)
    return target.getvalue()


def open_stream(key: bytes, envelope: bytes, check_data: bytes) -> bytes:
    target = io.BytesIO()
    suite1.open_stream(key, io.BytesIO(envelope), target, check_data)
    return target.getvalue()


class Checks:
    """Counts and names. The run is red if one name failed."""

    def __init__(self):
        self.passed = 0
        self.failed = []

    def that(self, name: str, good: bool) -> None:
        if good:
            self.passed += 1
        else:
            self.failed.append(name)

    def opens(self, name: str, expected: bytes, attempt) -> None:
        try:
            self.that(name, attempt() == expected)
        except NotOpened as error:
            self.that(f"{name}: {error}", False)

    def refused(self, name: str, attempt) -> None:
        try:
            attempt()
        except NotOpened:
            self.that(name, True)
        except Exception as error:  # A crash is not a clean refusal.
            self.that(f"{name}: {type(error).__name__}", False)
        else:
            self.that(name, False)

    def end(self, title: str) -> None:
        for name in self.failed[:20]:
            print(f"FAIL   {name}")
        print(f"python {title}: {self.passed} passed, {len(self.failed)} failed")
        if self.failed or not self.passed:
            sys.exit(1)


def control() -> None:
    """The three kinds of checks must see a planted fault."""
    planted = Checks()
    good = suite1.lock(DATA_BYTES, b"TEST-content", b"TEST-data")
    planted.that("same", b"a" == b"b")
    planted.opens(
        "opens", b"TEST-content", lambda: suite1.open_locked(DATA_BYTES, change(good, 20), b"TEST-data")
    )
    planted.refused("refused", lambda: suite1.open_locked(DATA_BYTES, good, b"TEST-data"))
    if planted.passed or len(planted.failed) != 3:
        sys.exit("python: a planted fault was not found")
    print("python control: 3 of 3 planted faults found")


def change(value: bytes, place: int) -> bytes:
    changed = bytearray(value)
    changed[place] ^= 1
    return bytes(changed)


# Kind -> fields of the check data, function to lock, function to open. Each takes a key first.
KINDS = {
    "packet": (PACKET, suite1.seal, suite1.unseal),
    "input": (INPUT, lock_stream, open_stream),
    "result": (RESULT, suite1.lock, suite1.open_locked),
    "output": (OUTPUT, lock_stream, open_stream),
}
STREAMS = ("input", "output")


def _symmetric(kind: str) -> bytes:
    uses = {"input": DATA_BYTES, "result": _answer_bytes(b"RESULT"), "output": _answer_bytes(b"OUTPUT")}
    return uses[kind]


def _pair(folder: Path) -> KeyPair:
    return KeyPair((folder / "private").read_bytes(), (folder / "public").read_bytes())


def keys(own: Path) -> None:
    own.mkdir()
    pair = suite1.new_key_pair()
    (own / "private").write_bytes(pair.private)
    (own / "public").write_bytes(pair.public)
    print(f"python key pair: private {len(pair.private)} bytes, public {len(pair.public)} bytes")


def make(own: Path, other: Path) -> None:
    public = (other / "public").read_bytes()
    for kind, (fields, lock, _) in KINDS.items():
        key = public if kind == "packet" else _symmetric(kind)
        for name, size in SIZES.items():
            (own / f"{kind}-{name}").write_bytes(lock(key, content(size), enc(*fields)))
    print(f"python made {len(KINDS)} kinds with {len(SIZES)} sizes")


def places(kind: str, size: int) -> list[int]:
    """Small values: every byte. Large ones: all of the head, and three places in each part."""
    if size < 1000:
        return list(range(size))
    found = set(range(64)) | {size - 1, size - 16, size - 17}
    if kind in STREAMS:
        for start in range(2, size, suite1.PART):
            end = min(start + suite1.PART, size)
            found |= {start, (start + end) // 2, end - 17, end - 1}
    else:
        found |= {size // 4, size // 2, size * 3 // 4}
    return sorted(place for place in found if 0 <= place < size)


def check(own: Path, other: Path) -> None:
    control()
    checks = Checks()
    pair = _pair(own)
    for kind, (fields, _, open_) in KINDS.items():
        key = pair if kind == "packet" else _symmetric(kind)
        wrong = _pair(other) if kind == "packet" else change(key, 31)
        before = checks.passed
        for name, size in SIZES.items():
            value = (other / f"{kind}-{name}").read_bytes()
            title = f"{kind} {name}"
            overhead = {"packet": 50, "result": 30}.get(kind, suite1.stream_size(size) - size)
            checks.that(f"{title}: size", len(value) == size + overhead)
            checks.opens(f"{title}: opens", content(size), lambda: open_(key, value, enc(*fields)))
            for place in places(kind, len(value)):
                changed = change(value, place)
                checks.refused(f"{title}: byte {place}", lambda: open_(key, changed, enc(*fields)))
            cuts = range(len(value)) if len(value) < 1000 else [len(value) - 1, len(value) - 16]
            if kind in STREAMS:
                cuts = [*cuts, *range(2 + suite1.PART, len(value), suite1.PART)]
            for cut in cuts:
                checks.refused(f"{title}: cut to {cut}", lambda: open_(key, value[:cut], enc(*fields)))
            for more in (1, 16, 200_000, suite1.PART):
                longer = value + bytes(more)
                checks.refused(f"{title}: {more} more", lambda: open_(key, longer, enc(*fields)))
            for number, field in enumerate(fields):
                other_fields = enc(*fields[:number], change(field, len(field) - 1), *fields[number + 1 :])
                checks.refused(f"{title}: field {number}", lambda: open_(key, value, other_fields))
            checks.refused(f"{title}: wrong key", lambda: open_(wrong, value, enc(*fields)))
        if kind in STREAMS:
            value = (other / f"{kind}-3-parts").read_bytes()
            second, third = 2 + suite1.PART, 2 + 2 * suite1.PART
            swapped = value[:second] + value[third:] + value[second:third]
            checks.that(f"{kind}: swapped has the same size", len(swapped) == len(value))
            checks.refused(f"{kind}: two parts swapped", lambda: open_(key, swapped, enc(*fields)))
        print(f"python opens {kind} of java: {len(SIZES)} sizes, {checks.passed - before} checks passed")
    # The raw private key of the other side also works after an import here.
    made_here = (own / "packet-1-part").read_bytes()
    checks.opens(
        "import of a raw private key",
        content(FIRST_PART),
        lambda: suite1.unseal(_pair(other), made_here, enc(*PACKET)),
    )
    checks.that("import of a pair that does not fit", _mixed_pair_refused(own, other))
    facts(other, checks)
    checks.end("check")


def _mixed_pair_refused(own: Path, other: Path) -> bool:
    mixed = KeyPair(_pair(own).private, _pair(other).public)
    value, info = (other / "packet-1-byte").read_bytes(), enc(*PACKET)
    try:
        opener = suite1.tink_opener(mixed)
        print("python fact: Tink alone, a pair that does not fit: import ACCEPTED")
        opener.decrypt(value[2:], info)
        print("python fact: Tink alone, a pair that does not fit: OPENS a packet for the private key")
    except tink.TinkError as error:
        print(f"python fact: Tink alone, a pair that does not fit: {error}")
    try:
        suite1.unseal(mixed, value, info)
    except ValueError as error:
        print(f"python fact: suite1.py, a pair that does not fit: {error}")
        return True
    return False


def facts(other: Path, checks: Checks) -> None:
    """What Tink does without the helper of suite1. Printed, and compared by a person."""
    data = enc(*INPUT)
    for name in ("1-byte", "1-part", "3-parts"):
        value = (other / f"input-{name}").read_bytes()[2:] + b"\x00"
        size = SIZES[name]
        stream = suite1.streaming(DATA_BYTES).new_decrypting_stream(io.BytesIO(value), data)
        try:
            same = stream.read() == content(size)
            print(f"python fact: Tink alone, {name}, one byte added: ACCEPTED, content the same: {same}")
        except tink.TinkError:
            print(f"python fact: Tink alone, {name}, one byte added: refused")

    value = (other / "input-3-parts").read_bytes()
    target = io.BytesIO()
    try:
        suite1.open_stream(DATA_BYTES, io.BytesIO(change(value, len(value) - 1)), target, data)
    except NotOpened:
        given = len(target.getvalue())
        print(f"python fact: 3 parts, last byte changed: {given} good bytes given out before the refusal")

    # A source that fails in the middle. "with" closes the stream, and Tink then ends it as if complete.
    kept = _Kept()
    try:
        with suite1.streaming(DATA_BYTES).new_encrypting_stream(kept, data) as stream:
            stream.write(content(1000))
            raise OSError("TEST-source failed")
    except OSError:
        pass
    try:
        short = suite1.streaming(DATA_BYTES).new_decrypting_stream(io.BytesIO(kept.bytes), data).read()
        print(f"python fact: Tink alone, source failed after 1000 bytes: opens as {len(short)} bytes")
    except tink.TinkError:
        print("python fact: Tink alone, source failed after 1000 bytes: does not open")
    target = io.BytesIO()
    try:
        suite1.lock_stream(DATA_BYTES, _Broken(), target, data)
    except OSError:
        pass
    checks.refused("a failed source gives no valid stream", lambda: open_stream(DATA_BYTES, target.getvalue(), data))

    text = content(SIZES["3-parts"])
    pair = suite1.new_key_pair()
    locked = lock_stream(DATA_BYTES, text, data)
    sealed = suite1.seal(pair.public, text, data)
    for title, work in (
        ("lock stream", lambda: lock_stream(DATA_BYTES, text, data)),
        ("open stream", lambda: open_stream(DATA_BYTES, locked, data)),
        ("seal", lambda: suite1.seal(pair.public, text, data)),
        ("unseal", lambda: suite1.unseal(pair, sealed, data)),
    ):
        print(f"python time: {title}, 3 parts, middle of 21 runs: {_milliseconds(work):.1f} ms")


def _milliseconds(work) -> float:
    times = []
    for _ in range(21):
        start = time.perf_counter()
        work()
        times.append((time.perf_counter() - start) * 1000)
    return statistics.median(times)


class _Kept(io.RawIOBase):
    def __init__(self):
        super().__init__()
        self.bytes = b""

    def writable(self) -> bool:
        return True

    def write(self, data) -> int:
        self.bytes += bytes(data)
        return len(data)


class _Broken(io.RawIOBase):
    """Gives one good block, then fails."""

    def __init__(self):
        super().__init__()
        self._used = False

    def readable(self) -> bool:
        return True

    def read(self, size: int = -1) -> bytes:
        if self._used:
            raise OSError("TEST-source failed")
        self._used = True
        return content(1000)


# --- Fixed values


def spec_values(spec: Path) -> dict[str, bytes]:
    """The rows of part 01, section 21.2. The values stay in their one home."""
    rows = re.findall(r"^\| (V\d+[a-c]?) \|.*\| `([0-9a-f]{64,})` \|$", spec.read_text("utf-8"), re.M)
    return {name: bytes.fromhex(value) for name, value in rows}


def own_values(checks: Checks, spec: Path) -> None:
    values = spec_values(spec)
    checks.that("V9a", _answer_bytes(b"RESULT") == values["V9a"])
    checks.that("V9b", _answer_bytes(b"OUTPUT") == values["V9b"])
    method = enc(b"docvault/v1/seal/method", ONE, ONE, VAULT, METHOD, INT_ONE)
    pair = KeyPair(values["V3b"], values["V3c"])
    data_key = enc(*_lock_fields(b"data-key", b"upload", RECORD, b"content", INT_ONE, INT_ONE))
    text = enc(*_lock_fields(b"content", b"upload", RECORD, b"content", INT_ONE))
    cases = {
        "V4": (VAULT_BYTES, lambda value: suite1.unseal(pair, value, method)),
        "V5": (DATA_BYTES, lambda value: suite1.open_locked(VAULT_BYTES, value, data_key)),
        "V6": (b"TEST-content", lambda value: suite1.open_locked(DATA_BYTES, value, text)),
        "V11": (b"TEST-content", lambda value: open_stream(DATA_BYTES, value, enc(*INPUT))),
    }
    for name, (expected, open_) in cases.items():
        value = values[name]
        before = len(checks.failed)
        checks.opens(name, expected, lambda: open_(value))
        for place in range(len(value)):
            checks.refused(f"{name}: byte {place}", lambda: open_(change(value, place)))
        if len(checks.failed) == before:
            print(f"python {name}: opens, and each of {len(value)} changed bytes is refused")


KEM = b"KEM\x00\x20"
HPKE = b"HPKE\x00\x20\x00\x01\x00\x02"


def _extract(suite: bytes, salt: bytes, label: bytes, data: bytes) -> bytes:
    return hkdf_extract(salt, b"HPKE-v1" + suite + label + data)


def _expand(suite: bytes, key: bytes, label: bytes, info: bytes, length: int) -> bytes:
    return hkdf_expand(key, length.to_bytes(2, "big") + b"HPKE-v1" + suite + label + info, length)


def _shared(private: bytes, public: bytes, encapsulated: bytes, receiver: bytes) -> bytes:
    agreed = X25519PrivateKey.from_private_bytes(private).exchange(X25519PublicKey.from_public_bytes(public))
    return _expand(KEM, _extract(KEM, b"", b"eae_prk", agreed), b"shared_secret", encapsulated + receiver, 32)


def _schedule(shared: bytes, info: bytes) -> dict[str, bytes]:
    context = b"\x00" + _extract(HPKE, b"", b"psk_id_hash", b"") + _extract(HPKE, b"", b"info_hash", info)
    secret = _extract(HPKE, shared, b"secret", b"")
    return {
        "key_schedule_context": context,
        "secret": secret,
        "key": _expand(HPKE, secret, b"key", context, 32),
        "base_nonce": _expand(HPKE, secret, b"base_nonce", context, 12),
        "exporter_secret": _expand(HPKE, secret, b"exp", context, 32),
    }


def rfc_values(checks: Checks, rfc: Path, out: Path) -> None:
    """The messages of the file have check data, and Tink has none for HPKE. So the steps of the RFC
    are compared with the file, and Tink then opens a message made with the key and nonce of the file."""
    wanted = {"mode": 0, "kem_id": 0x20, "kdf_id": 1, "aead_id": 2}
    entries = [e for e in json.loads(rfc.read_text()) if all(e[k] == v for k, v in wanted.items())]
    checks.that("one RFC entry", len(entries) == 1)
    entry = entries[0]
    raw = {name: bytes.fromhex(value) for name, value in entry.items() if isinstance(value, str)}
    before = checks.passed
    for side in "RE":
        private = _expand(KEM, _extract(KEM, b"", b"dkp_prk", raw[f"ikm{side}"]), b"sk", b"", 32)
        checks.that(f"sk{side}m", private == raw[f"sk{side}m"])
        public = X25519PrivateKey.from_private_bytes(private).public_key().public_bytes_raw()
        checks.that(f"pk{side}m", public == raw[f"pk{side}m"])
    checks.that("enc", raw["enc"] == raw["pkEm"])
    shared = _shared(raw["skRm"], raw["enc"], raw["enc"], raw["pkRm"])
    checks.that("shared_secret", shared == raw["shared_secret"])
    steps = _schedule(shared, raw["info"])
    for name, value in steps.items():
        checks.that(name, value == raw[name])
    for number, message in enumerate(entry["encryptions"]):
        nonce = (int.from_bytes(steps["base_nonce"], "big") ^ number).to_bytes(12, "big")
        data, text, locked = (bytes.fromhex(message[name]) for name in ("aad", "pt", "ct"))
        checks.that(f"nonce {number}", nonce == bytes.fromhex(message["nonce"]))
        checks.that(f"ct {number}", AESGCM(steps["key"]).encrypt(nonce, text, data) == locked)
        # Tink for AES-GCM takes check data, so it opens the message of the file itself.
        checks.opens(
            f"Tink AES-GCM {number}",
            text,
            lambda: suite1.open_locked(steps["key"], suite1.HEAD + nonce + locked, data),
        )
    for number, export in enumerate(entry["exports"]):
        value = _expand(HPKE, steps["exporter_secret"], b"sec", bytes.fromhex(export["exporter_context"]), export["L"])
        checks.that(f"export {number}", value == bytes.fromhex(export["exported_value"]))

    text = bytes.fromhex(entry["encryptions"][0]["pt"])
    pair = KeyPair(raw["skRm"], raw["pkRm"])
    fixed = suite1.HEAD + raw["enc"] + AESGCM(raw["key"]).encrypt(raw["base_nonce"], text, b"")
    checks.opens("Tink HPKE opens with the values of the file", text, lambda: suite1.unseal(pair, fixed, raw["info"]))
    checks.refused("Tink HPKE, other info", lambda: suite1.unseal(pair, fixed, raw["info"] + b"a"))
    sealed = suite1.seal(raw["pkRm"], text, raw["info"])[2:]
    mine = _schedule(_shared(raw["skRm"], sealed[:32], sealed[:32], raw["pkRm"]), raw["info"])
    checks.that("The steps open a message of Tink", AESGCM(mine["key"]).decrypt(mine["base_nonce"], sealed[32:], b"") == text)
    out.write_text(hashlib.sha256(fixed).hexdigest() + "\n")
    if not checks.failed:
        print(f"python RFC 9180: {checks.passed - before} checks, {len(entry['encryptions'])} messages")


def main() -> None:
    names = ("tink", "protobuf", "absl-py", "bazel-runfiles", "cryptography")
    print(f"Python {platform.python_version()}, " + ", ".join(f"{name} {version(name)}" for name in names))
    command, *rest = sys.argv[1:]
    folders = [Path(text) for text in rest]
    if command == "vectors":
        spec, rfc, out = folders
        control()
        checks = Checks()
        own_values(checks, spec)
        rfc_values(checks, rfc, out)
        checks.end("vectors")
    else:
        {"keys": keys, "make": make, "check": check}[command](*folders)


main()
