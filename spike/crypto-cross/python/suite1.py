"""Suite 1 of part 01 for Python: a trial of the later docproc/crypto.py. Needs only Tink.

Tink for Python has no classes for single keys. It reads a key set, so a raw key is put into the
protobuf messages of Tink, and a raw public key is taken out of them.
"""

import io
import shutil
from typing import BinaryIO, NamedTuple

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

HEAD = b"\x01\x01"  # format version and suite, part 01, section 5
PART = 1_048_576
STREAM_HEADER = 40
TAG = 16
FIRST_PART = PART - STREAM_HEADER - TAG  # readable bytes in the first full part
NEXT_PART = PART - TAG  # readable bytes in each other full part

_URL = "type.googleapis.com/google.crypto.tink."
_HPKE = hpke_pb2.HpkeParams(
    kem=hpke_pb2.DHKEM_X25519_HKDF_SHA256,
    kdf=hpke_pb2.HKDF_SHA256,
    aead=hpke_pb2.AES_256_GCM,
)
_STREAM = aes_gcm_hkdf_streaming_pb2.AesGcmHkdfStreamingParams(
    ciphertext_segment_size=PART, derived_key_size=32, hkdf_hash_type=common_pb2.SHA256
)


class NotOpened(Exception):
    """Wrong key, wrong check data, or changed bytes."""


class KeyPair(NamedTuple):
    private: bytes
    public: bytes


def enc(*fields: bytes) -> bytes:
    """Part 01, section 4. The label is the first field."""
    return b"".join(len(field).to_bytes(2, "big") + field for field in fields)


# --- Raw keys


def _import(name: str, message, material) -> tink.KeysetHandle:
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


def _aead(key: bytes) -> aead.Aead:
    message = aes_gcm_pb2.AesGcmKey(version=0, key_value=key)
    return _import("AesGcmKey", message, tink_pb2.KeyData.SYMMETRIC).primitive(aead.Aead)


def streaming(key: bytes) -> streaming_aead.StreamingAead:
    message = aes_gcm_hkdf_streaming_pb2.AesGcmHkdfStreamingKey(
        version=0, params=_STREAM, key_value=key
    )
    handle = _import("AesGcmHkdfStreamingKey", message, tink_pb2.KeyData.SYMMETRIC)
    return handle.primitive(streaming_aead.StreamingAead)


def _public_message(public: bytes) -> hpke_pb2.HpkePublicKey:
    return hpke_pb2.HpkePublicKey(version=0, params=_HPKE, public_key=public)


def _sealer(public: bytes) -> hybrid.HybridEncrypt:
    material = tink_pb2.KeyData.ASYMMETRIC_PUBLIC
    handle = _import("HpkePublicKey", _public_message(public), material)
    return handle.primitive(hybrid.HybridEncrypt)


def tink_opener(pair: KeyPair) -> hybrid.HybridDecrypt:
    """Tink for Python takes a public key that does not belong to the private key. Tink for Java refuses it."""
    message = hpke_pb2.HpkePrivateKey(
        version=0, public_key=_public_message(pair.public), private_key=pair.private
    )
    handle = _import("HpkePrivateKey", message, tink_pb2.KeyData.ASYMMETRIC_PRIVATE)
    return handle.primitive(hybrid.HybridDecrypt)


def _opener(pair: KeyPair) -> hybrid.HybridDecrypt:
    """A small message to the own public key shows that the two keys belong together."""
    opener = tink_opener(pair)
    probe = _sealer(pair.public).encrypt(b"", b"")
    try:
        opener.decrypt(probe, b"")
    except tink.TinkError as error:
        raise ValueError("The public key does not belong to the private key") from error
    return opener


def new_key_pair() -> KeyPair:
    """Tink makes the pair, and the raw bytes are read out of the key set."""
    template = hybrid.hybrid_key_templates.DHKEM_X25519_HKDF_SHA256_HKDF_SHA256_AES_256_GCM_RAW
    handle = tink.new_keyset_handle(template)
    text = proto_keyset_format.serialize(handle, secret_key_access.TOKEN)
    value = tink_pb2.Keyset.FromString(text).key[0].key_data.value
    private = hpke_pb2.HpkePrivateKey.FromString(value)
    return KeyPair(private.private_key, raw_public_key(handle.public_keyset_handle()))


def raw_public_key(handle: tink.KeysetHandle) -> bytes:
    text = proto_keyset_format.serialize_without_secret(handle)
    value = tink_pb2.Keyset.FromString(text).key[0].key_data.value
    return hpke_pb2.HpkePublicKey.FromString(value).public_key


# --- lock, seal


def _body(envelope: bytes) -> bytes:
    if envelope[:2] != HEAD:
        raise NotOpened("UNKNOWN_FORMAT")
    return envelope[2:]


def lock(key: bytes, content: bytes, check_data: bytes) -> bytes:
    return HEAD + _aead(key).encrypt(content, check_data)


def open_locked(key: bytes, envelope: bytes, check_data: bytes) -> bytes:
    body = _body(envelope)
    try:
        return _aead(key).decrypt(body, check_data)
    except tink.TinkError as error:
        raise NotOpened("NOT_OPENED") from error


def seal(public: bytes, content: bytes, info: bytes) -> bytes:
    return HEAD + _sealer(public).encrypt(content, info)


def unseal(pair: KeyPair, envelope: bytes, info: bytes) -> bytes:
    body = _body(envelope)
    try:
        return _opener(pair).decrypt(body, info)
    except tink.TinkError as error:
        raise NotOpened("NOT_OPENED") from error


# --- stream


def stream_size(content_size: int) -> int:
    """Size of the envelope. The last part can be full, and there is always one part."""
    parts = 1
    if content_size > FIRST_PART:
        parts += -(-(content_size - FIRST_PART) // NEXT_PART)
    return len(HEAD) + STREAM_HEADER + content_size + parts * TAG


class _Target(io.RawIOBase):
    """Tink closes its target, and also writes a valid last part when the source failed."""

    def __init__(self, target: BinaryIO):
        super().__init__()
        self._target = target
        self.stopped = False

    def writable(self) -> bool:
        return True

    def write(self, data) -> int:
        if not self.stopped:
            self._target.write(data)
        return len(data)


class _Source(io.RawIOBase):
    """Counts the bytes that Tink took."""

    def __init__(self, source: BinaryIO):
        super().__init__()
        self._source = source
        self.count = 0

    def readable(self) -> bool:
        return True

    def read(self, size: int = -1) -> bytes:
        data = self._source.read(size)
        self.count += len(data)
        return data


def lock_stream(key: bytes, source: BinaryIO, target: BinaryIO, check_data: bytes) -> None:
    target.write(HEAD)
    guarded = _Target(target)
    stream = streaming(key).new_encrypting_stream(guarded, check_data)
    try:
        shutil.copyfileobj(source, stream)
    except BaseException:
        guarded.stopped = True
        raise
    finally:
        stream.close()


def open_stream(key: bytes, source: BinaryIO, target: BinaryIO, check_data: bytes) -> int:
    """The target is complete only if this returns. On NotOpened the caller must drop it."""
    _body(source.read(2))
    counted = _Source(source)
    size = 0
    try:
        stream = streaming(key).new_decrypting_stream(counted, check_data)
        while chunk := stream.read(65_536):
            target.write(chunk)
            size += len(chunk)
    except tink.TinkError as error:
        raise NotOpened("NOT_OPENED") from error
    # Tink stops after a full last part and does not look for more bytes. So compare the size.
    while counted.read(65_536):
        pass
    if len(HEAD) + counted.count != stream_size(size):
        raise NotOpened("NOT_OPENED")
    return size
