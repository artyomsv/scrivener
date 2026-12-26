"""All crypto of docproc: suite 1 of part 01, with Tink. No other file uses a crypto library.

Tink for Python has no classes for single keys. It reads a key set, so a raw key is put into the
protobuf messages of Tink, and a raw public key is taken out of them.
"""

import io
from collections.abc import Buffer
from dataclasses import dataclass, field
from typing import Any, Protocol
from uuid import UUID

import tink
from tink import aead, hybrid, proto_keyset_format, secret_key_access, streaming_aead
from tink.proto import (
    aes_gcm_hkdf_streaming_pb2,
    aes_gcm_pb2,
    common_pb2,
    hpke_pb2,
    tink_pb2,
)

aead.register()
hybrid.register()
streaming_aead.register()

FORMAT_VERSION = 1
SUITE = 1
KEY_SIZE = 32
MAX_CONTENT = 16 * 1024 * 1024
MAX_SEALED_CONTENT = 4 * 1024 * 1024

_HEAD = bytes([FORMAT_VERSION, SUITE])
_NONCE = 12
_TAG = 16
_PART = 1_048_576
_STREAM_HEADER = 40
_FIRST_PART = _PART - _STREAM_HEADER - _TAG  # readable bytes in the first full part
_NEXT_PART = _PART - _TAG  # readable bytes in each other full part
_CHUNK = 65_536

_URL = "type.googleapis.com/google.crypto.tink."
_HPKE = hpke_pb2.HpkeParams(
    kem=hpke_pb2.DHKEM_X25519_HKDF_SHA256,
    kdf=hpke_pb2.HKDF_SHA256,
    aead=hpke_pb2.AES_256_GCM,
)
_STREAM = aes_gcm_hkdf_streaming_pb2.AesGcmHkdfStreamingParams(
    ciphertext_segment_size=_PART, derived_key_size=KEY_SIZE, hkdf_hash_type=common_pb2.SHA256
)


class NotOpened(Exception):
    """Wrong key, wrong check data or changed bytes: all the same. It never says which one."""


class UnknownFormat(NotOpened):
    """Another format version or suite. Nobody tries another way to open it."""


class Readable(Protocol):
    def read(self, size: int = -1, /) -> bytes: ...


class Writable(Protocol):
    def write(self, data: bytes, /) -> object: ...


# --- What a value is bound to (part 01, section 4)


def _enc(label: str, *fields: bytes) -> bytes:
    """Each field with its length in two bytes. The label is the first one."""
    return b"".join(len(one).to_bytes(2, "big") + one for one in (label.encode(), *fields))


def _int(number: int) -> bytes:
    """Four bytes with a sign, but never below zero."""
    if number < 0:
        raise ValueError("A bound number is never negative")
    return number.to_bytes(4, "big", signed=True)


class LockContext(Protocol):
    """The check data of a locked value or of a stream."""

    def check_data(self) -> bytes: ...


@dataclass(frozen=True)
class JobPacketContext:
    """The packet of one attempt. The pod UID is an empty text without a proof of the pod."""

    vault_id: UUID
    job_id: UUID
    attempt: int
    pod_uid: str

    def info(self) -> bytes:
        return _enc(
            "docvault/v1/seal/job-packet",
            _HEAD[:1],
            _HEAD[1:],
            self.vault_id.bytes,
            self.job_id.bytes,
            _int(self.attempt),
            self.pod_uid.encode(),
        )


@dataclass(frozen=True)
class ContentContext:
    """The content of a record, for example a stored file."""

    vault_id: UUID
    record_type: str
    record_id: UUID
    part: str
    record_version: int

    def check_data(self) -> bytes:
        return _enc(
            "docvault/v1/lock/content",
            _HEAD[:1],
            _HEAD[1:],
            self.vault_id.bytes,
            self.record_type.encode(),
            self.record_id.bytes,
            self.part.encode(),
            _int(self.record_version),
        )


@dataclass(frozen=True)
class ResultContext:
    """Number 0 is the result document, for "lock". The others are outputs, for "lock_stream"."""

    vault_id: UUID
    job_id: UUID
    attempt: int
    job_type: str
    number: int

    def check_data(self) -> bytes:
        return _enc(
            "docvault/v1/lock/result",
            _HEAD[:1],
            _HEAD[1:],
            self.vault_id.bytes,
            b"job_result",
            self.job_id.bytes,
            b"result",
            _int(self.attempt),
            self.job_type.encode(),
            _int(self.number),
        )


# --- Raw keys


def _import(name: str, message: Any, material: Any) -> Any:
    """A key set with this one key and without a prefix."""
    key = tink_pb2.Keyset.Key(
        key_data=tink_pb2.KeyData(
            type_url=_URL + name, value=message.SerializeToString(), key_material_type=material
        ),
        status=tink_pb2.ENABLED,
        key_id=1,
        output_prefix_type=tink_pb2.RAW,
    )
    keyset = tink_pb2.Keyset(primary_key_id=1, key=[key])
    return proto_keyset_format.parse(keyset.SerializeToString(), secret_key_access.TOKEN)


def _raw(key: Buffer) -> bytes:
    """Tink also takes a key of 16 bytes. Suite 1 does not."""
    raw = bytes(key)
    if len(raw) != KEY_SIZE:
        raise ValueError(f"A key has {KEY_SIZE} bytes")
    return raw


def _aead(key: Buffer) -> Any:
    message = aes_gcm_pb2.AesGcmKey(version=0, key_value=_raw(key))
    return _import("AesGcmKey", message, tink_pb2.KeyData.SYMMETRIC).primitive(aead.Aead)


def _streaming(key: Buffer) -> Any:
    message = aes_gcm_hkdf_streaming_pb2.AesGcmHkdfStreamingKey(
        version=0, params=_STREAM, key_value=_raw(key)
    )
    handle = _import("AesGcmHkdfStreamingKey", message, tink_pb2.KeyData.SYMMETRIC)
    return handle.primitive(streaming_aead.StreamingAead)


def _public_message(public: bytes) -> Any:
    return hpke_pb2.HpkePublicKey(version=0, params=_HPKE, public_key=_raw(public))


def _sealer(public: bytes) -> Any:
    material = tink_pb2.KeyData.ASYMMETRIC_PUBLIC
    handle = _import("HpkePublicKey", _public_message(public), material)
    return handle.primitive(hybrid.HybridEncrypt)


def _opener(private: bytes, public: bytes) -> Any:
    message = hpke_pb2.HpkePrivateKey(
        version=0, public_key=_public_message(public), private_key=_raw(private)
    )
    handle = _import("HpkePrivateKey", message, tink_pb2.KeyData.ASYMMETRIC_PRIVATE)
    return handle.primitive(hybrid.HybridDecrypt)


@dataclass(frozen=True)
class KeyPair:
    """Two raw X25519 keys that belong together."""

    private: bytes = field(repr=False)
    public: bytes

    def __post_init__(self) -> None:
        """Tink for Python takes a public key of another pair. A small message shows it."""
        try:
            probe = _sealer(self.public).encrypt(b"", b"")
            _opener(self.private, self.public).decrypt(probe, b"")
        except tink.TinkError as error:
            raise ValueError("The public key does not belong to the private key") from error


def new_key_pair() -> KeyPair:
    """Tink makes the pair, and the raw bytes are read out of the key set."""
    template = hybrid.hybrid_key_templates.DHKEM_X25519_HKDF_SHA256_HKDF_SHA256_AES_256_GCM_RAW
    keyset = proto_keyset_format.serialize(
        tink.new_keyset_handle(template), secret_key_access.TOKEN
    )
    value = tink_pb2.Keyset.FromString(keyset).key[0].key_data.value
    message = hpke_pb2.HpkePrivateKey.FromString(value)
    return KeyPair(message.private_key, message.public_key.public_key)


# --- lock and seal


def _body(envelope: bytes, max_size: int) -> bytes:
    if len(envelope) < len(_HEAD) or len(envelope) > max_size:
        raise NotOpened
    if envelope[: len(_HEAD)] != _HEAD:
        raise UnknownFormat
    return envelope[len(_HEAD) :]


def lock(key: Buffer, content: bytes, context: LockContext) -> bytes:
    if len(content) > MAX_CONTENT:
        raise ValueError(f"A locked value has max {MAX_CONTENT} bytes")
    locked: bytes = _aead(key).encrypt(content, context.check_data())
    return _HEAD + locked


def open_locked(key: Buffer, envelope: bytes, context: LockContext) -> bytes:
    body = _body(envelope, len(_HEAD) + _NONCE + MAX_CONTENT + _TAG)
    try:
        content: bytes = _aead(key).decrypt(body, context.check_data())
    except tink.TinkError as error:
        raise NotOpened from error
    return content


def seal(public: bytes, content: bytes, context: JobPacketContext) -> bytes:
    if len(content) > MAX_SEALED_CONTENT:
        raise ValueError(f"A sealed value has max {MAX_SEALED_CONTENT} bytes")
    sealed: bytes = _sealer(public).encrypt(content, context.info())
    return _HEAD + sealed


def unseal(pair: KeyPair, envelope: bytes, context: JobPacketContext) -> bytes:
    body = _body(envelope, len(_HEAD) + KEY_SIZE + MAX_SEALED_CONTENT + _TAG)
    try:
        content: bytes = _opener(pair.private, pair.public).decrypt(body, context.info())
    except tink.TinkError as error:
        raise NotOpened from error
    return content


# --- stream


def stream_size(content_size: int) -> int:
    """The size of the locked stream. The last part can be full, and there is always one part."""
    if content_size < 0:
        raise ValueError("A content has no negative size")
    parts = 1
    if content_size > _FIRST_PART:
        parts += -(-(content_size - _FIRST_PART) // _NEXT_PART)
    return len(_HEAD) + _STREAM_HEADER + content_size + parts * _TAG


class _Target(io.RawIOBase):
    """Takes the bytes of Tink. After a fault nothing more goes out.

    At its closing Tink writes a valid last part, also when the source failed before. Then a short
    stream would open as if it was complete.
    """

    def __init__(self, target: Writable) -> None:
        super().__init__()
        self._target = target
        self._fault: BaseException | None = None
        self._stopped = False

    def writable(self) -> bool:
        return True

    def write(self, data: Any) -> int:
        """Tink hides a fault of the target, so it is kept here for "check"."""
        if not self._stopped:
            try:
                self._target.write(data)
            except BaseException as fault:
                self._fault = fault
                self.stop()
        return len(data)

    def stop(self) -> None:
        self._stopped = True

    def check(self) -> None:
        if self._fault is not None:
            raise self._fault


class _Source(io.RawIOBase):
    """Gives bytes to Tink, counts them and keeps a fault, because Tink hides it."""

    def __init__(self, source: Readable) -> None:
        super().__init__()
        self._source = source
        self.count = 0
        self.fault: BaseException | None = None

    def readable(self) -> bool:
        return True

    def read(self, size: int = -1) -> bytes:
        try:
            data = self._source.read(size)
        except BaseException as fault:
            self.fault = fault
            raise
        self.count += len(data)
        return data


def lock_stream(key: Buffer, source: Readable, target: Writable, context: LockContext) -> None:
    """After any fault the target holds a stream that does not open. The caller drops it."""
    target.write(_HEAD)
    guarded = _Target(target)
    stream = _streaming(key).new_encrypting_stream(guarded, context.check_data())
    try:
        while chunk := source.read(_CHUNK):
            stream.write(chunk)
            guarded.check()
    except BaseException:
        guarded.stop()
        raise
    finally:
        stream.close()
    guarded.check()


def open_stream(key: Buffer, source: Readable, target: Writable, context: LockContext) -> int:
    """Gives the size of the content. The target is complete only when this returns.

    Good parts come out before a bad one is found. So after a fault the caller drops the target.
    """
    _body(source.read(len(_HEAD)), len(_HEAD))
    counted = _Source(source)
    size = 0
    try:
        stream = _streaming(key).new_decrypting_stream(counted, context.check_data())
        while chunk := stream.read(_CHUNK):
            target.write(chunk)
            size += len(chunk)
    except tink.TinkError as error:
        if counted.fault is not None:
            raise counted.fault from None
        raise NotOpened from error
    # Tink stops after a full last part and does not look for more bytes. So compare the size.
    while counted.read(_CHUNK):
        pass
    if len(_HEAD) + counted.count != stream_size(size):
        raise NotOpened
    return size
