"""T-CRY-02, T-CRY-05: suite 1 in Python. Java has the same tests in vault-crypto."""

import json
from dataclasses import fields, replace
from typing import Any
from uuid import UUID

import pytest

from docproc import crypto
from tests.samples import (
    CONTENT,
    JOB_ID,
    ROOT,
    VAULT_ID,
    Bytes,
    content,
    key,
    lock_stream,
    open_stream,
)

VECTORS = json.loads(
    (ROOT / "vault-crypto/src/test/vectors/suite-1.json").read_text(encoding="utf-8")
)
ENCODINGS = {one["id"]: bytes.fromhex(one["bytes"]) for one in VECTORS["encodings"]}
VALUES = {one["id"]: one for one in VECTORS["values"]}

PACKET = crypto.JobPacketContext(VAULT_ID, JOB_ID, 1, "")
RESULT = crypto.ResultContext(VAULT_ID, JOB_ID, 1, "SCAN", 0)
OUTPUT = crypto.ResultContext(VAULT_ID, JOB_ID, 1, "OCR", 1)

FIRST = 1_048_520  # readable bytes in the first full part
NEXT = 1_048_560  # readable bytes in each other full part
PART = 1_048_576
BEFORE_PARTS = 2  # format version and suite

# Published values of NIST for AES-GCM (CAVS 14.0), the same rows as in AesGcmTest.java:
# key, nonce, check data, locked text, tag and text.
PUBLISHED = [
    (
        "54e352ea1d84bfe64a1011096111fbe7668ad2203d902a01458c3bbd85bfce14",
        "df7c3bca00396d0c018495d9",
        "7e968d71b50c1f11fd001f3fef49d045",
        "426e0efc693b7be1f3018db7ddbb7e4d",
        "ee8257795be6a1164d7e1d2d6cac77a7",
        "85fc3dfad9b5a8d3258e4fc44571bd3b",
    ),
    (
        "42f6c25159b8655380f052dd5dad180e76813b60eb813665c5015f26cf32e8f1",
        "7248a5ed48f4f1b4a9db3826",
        "8e3c74f127dbfe29ac4de0a7c3240ee8aa8d38a82f38ad6b480236c8cd4232057a5502e936bfe22225830fa195a8afce",
        "26325c3463813a7d59d184a330ef80959637fa6db4f5db3062d3d2ec7e32d82a",
        "4f39c63d4f215d5b39a58853d3842175",
        "9a329cb45b0093e9c00615137dd7dbd1f8b525999af3bfc222315f41817717a7",
    ),
    (
        "5f72046245d3f4a0877e50a86554bfd57d1c5e073d1ed3b5451f6d0fc2a8507a",
        "ea6f5b391e44b751b26bce6f",
        "9b3a68c941d42744673fb60fea49075eae77322e7e70e34502c115b6495ebfc796d6290807653c6b53cd84281bd0311656d0013f44619d2748177e99e8f8347c989a7b59f9d8dcf00f31db0684a4a83e037e8777bae55f799b0d",
        "0e6e0b2114c40769c15958d965a14dcf50b680e0185a4409d77d894ca15b1e698dd83b3536b18c05d8cd0873d1edce8150ecb5",
        "fdaaff86ceb937502cd9012d03585800",
        "b0a881b751cc1eb0c912a4cf9bd971983707dbd2411725664503455c55db25cdb19bc669c2654a3a8011de6bf7eff3f9f07834",
    ),
]
# The same, but the tag is wrong.
PUBLISHED_WRONG = [
    (
        "9a0343f850a6427120f764789ffec6d237447b898fbf51d2182f065d3861497d",
        "3deef6f453dd70d92143adcd",
        "dbb8226a624520863db6897017b2a4f8",
        "e93165935ac18e3a2845d15fe31a9286",
        "f5fc50d18766bc3d9e16dd136d45816b",
    ),
    (
        "fff8747f38466904e99409f9dd8ed202f0e1a3e9e4768fe7f3a0b39c523bbbef",
        "bd4ea7d286dfc0948145e37d",
        "d95546e9a05a8363f848419ce4d96f148a2d722f2bc15e5b6599b7eef1fb8ac52b3a2cf97cd6fecc67fa0bde6367b575",
        "e8b7aed2ece9207ec158dc6d9b6fbf941197964820a9b0e5d8d30969c89b3e77",
        "2379d116e1152171fbc184bc8b760845",
    ),
]


class Raw:
    """Check data that is no row of the specification."""

    def __init__(self, data: str) -> None:
        self._data = bytes.fromhex(data)

    def check_data(self) -> bytes:
        return self._data


def value(name: str, part: str) -> bytes:
    return bytes.fromhex(VALUES[name][part])


@pytest.fixture(scope="module")
def pair() -> crypto.KeyPair:
    return crypto.new_key_pair()


# --- Published and own values


@pytest.mark.parametrize(("raw", "nonce", "check_data", "text", "tag", "expected"), PUBLISHED)
@pytest.mark.covers("NFR-06")
def test_the_published_values_open(
    raw: str, nonce: str, check_data: str, text: str, tag: str, expected: str
) -> None:
    envelope = b"\1\1" + bytes.fromhex(nonce + text + tag)

    opened = crypto.open_locked(bytes.fromhex(raw), envelope, Raw(check_data))

    assert opened == bytes.fromhex(expected)


@pytest.mark.parametrize(("raw", "nonce", "check_data", "text", "tag"), PUBLISHED_WRONG)
def test_the_published_wrong_values_do_not_open(
    raw: str, nonce: str, check_data: str, text: str, tag: str
) -> None:
    envelope = b"\1\1" + bytes.fromhex(nonce + text + tag)

    with pytest.raises(crypto.NotOpened):
        crypto.open_locked(bytes.fromhex(raw), envelope, Raw(check_data))


def test_the_encodings_are_those_of_the_specification() -> None:
    assert PACKET.info() == ENCODINGS["E1"]
    assert replace(PACKET, pod_uid="TEST-pod").info() == ENCODINGS["E8"]
    assert CONTENT.check_data() == ENCODINGS["V11"]
    assert RESULT.check_data() == ENCODINGS["E5"]
    assert OUTPUT.check_data() == ENCODINGS["V15"]


def test_the_own_values_open() -> None:
    known = crypto.KeyPair(value("V13a", "input"), value("V13a", "output"))

    assert crypto.unseal(known, value("V13b", "envelope"), PACKET) == b"TEST-packet"
    assert crypto.open_locked(value("V14", "input"), value("V14", "envelope"), RESULT) == (
        b"TEST-result"
    )
    assert open_stream(value("V11", "input"), value("V11", "envelope"), CONTENT) == b"TEST-content"
    assert open_stream(value("V15", "input"), value("V15", "envelope"), OUTPUT) == b"TEST-output"


# --- Keys


def test_each_pair_is_new() -> None:
    first, second = crypto.new_key_pair(), crypto.new_key_pair()

    assert len(first.public) == len(first.private) == 32
    assert first.public != second.public
    assert first.private.hex() not in repr(first)
    assert str(first.private) not in repr(first)


def test_a_public_key_of_another_pair_is_refused(pair: crypto.KeyPair) -> None:
    with pytest.raises(ValueError, match="does not belong"):
        crypto.KeyPair(pair.private, crypto.new_key_pair().public)


@pytest.mark.parametrize("size", [0, 16, 31, 33])
def test_a_key_of_another_size_is_refused(size: int) -> None:
    short = bytes(size)

    with pytest.raises(ValueError, match="32 bytes"):
        crypto.lock(short, b"", RESULT)
    with pytest.raises(ValueError, match="32 bytes"):
        lock_stream(short, b"", CONTENT)
    with pytest.raises(ValueError, match="32 bytes"):
        crypto.seal(short, b"", PACKET)
    with pytest.raises(ValueError, match="32 bytes"):
        crypto.KeyPair(short, short)


# --- Another context, other bytes


def changed(context: Any) -> list[Any]:
    """The context with one other field, for each field. A new field is here by itself."""
    all_changed = []
    for one in fields(context):
        now = getattr(context, one.name)
        other: Any = now + "x" if isinstance(now, str) else None
        if isinstance(now, int):
            other = now + 1
        if isinstance(now, UUID):
            other = UUID(int=now.int + 1)
        assert other is not None, one.name
        all_changed.append(replace(context, **{one.name: other}))
    return all_changed


def test_each_field_of_the_packet_is_bound(pair: crypto.KeyPair) -> None:
    sealed = crypto.seal(pair.public, b"TEST-packet", PACKET)

    assert crypto.unseal(pair, sealed, PACKET) == b"TEST-packet"
    for other in changed(PACKET):
        with pytest.raises(crypto.NotOpened):
            crypto.unseal(pair, sealed, other)
    with pytest.raises(crypto.NotOpened):
        crypto.unseal(crypto.new_key_pair(), sealed, PACKET)


def test_each_field_of_the_result_is_bound() -> None:
    locked = crypto.lock(key(1), b"TEST-result", RESULT)

    assert crypto.open_locked(key(1), locked, RESULT) == b"TEST-result"
    for other in changed(RESULT):
        with pytest.raises(crypto.NotOpened):
            crypto.open_locked(key(1), locked, other)
    with pytest.raises(crypto.NotOpened):
        crypto.open_locked(key(2), locked, RESULT)


@pytest.mark.parametrize("context", [CONTENT, OUTPUT])
def test_each_field_of_a_stream_is_bound(context: Any) -> None:
    locked = lock_stream(key(1), b"TEST-content", context)

    assert open_stream(key(1), locked, context) == b"TEST-content"
    for other in changed(context):
        with pytest.raises(crypto.NotOpened):
            open_stream(key(1), locked, other)
    with pytest.raises(crypto.NotOpened):
        open_stream(key(2), locked, context)


def test_a_changed_byte_does_not_open(pair: crypto.KeyPair) -> None:
    sealed = crypto.seal(pair.public, b"TEST", PACKET)
    locked = crypto.lock(key(1), b"TEST", RESULT)
    stream = lock_stream(key(1), b"TEST", CONTENT)

    for place in range(len(sealed)):
        with pytest.raises(crypto.NotOpened):
            crypto.unseal(pair, flipped(sealed, place), PACKET)
    for place in range(len(locked)):
        with pytest.raises(crypto.NotOpened):
            crypto.open_locked(key(1), flipped(locked, place), RESULT)
    for place in range(len(stream)):
        with pytest.raises(crypto.NotOpened):
            open_stream(key(1), flipped(stream, place), CONTENT)


def flipped(envelope: bytes, place: int) -> bytes:
    other = bytearray(envelope)
    other[place] ^= 1
    return bytes(other)


@pytest.mark.parametrize("head", [b"\2\1", b"\1\2", b"\0\1"])
def test_another_version_or_suite_is_not_tried(pair: crypto.KeyPair, head: bytes) -> None:
    sealed = head + crypto.seal(pair.public, b"TEST", PACKET)[2:]
    locked = head + crypto.lock(key(1), b"TEST", RESULT)[2:]
    stream = head + lock_stream(key(1), b"TEST", CONTENT)[2:]

    with pytest.raises(crypto.UnknownFormat):
        crypto.unseal(pair, sealed, PACKET)
    with pytest.raises(crypto.UnknownFormat):
        crypto.open_locked(key(1), locked, RESULT)
    with pytest.raises(crypto.UnknownFormat):
        open_stream(key(1), stream, CONTENT)


@pytest.mark.parametrize("size", range(30))
def test_a_short_value_does_not_open(pair: crypto.KeyPair, size: int) -> None:
    short = b"\1\1".ljust(size, b"\0")[:size]

    with pytest.raises(crypto.NotOpened):
        crypto.unseal(pair, short, PACKET)
    with pytest.raises(crypto.NotOpened):
        crypto.open_locked(key(1), short, RESULT)
    with pytest.raises(crypto.NotOpened):
        open_stream(key(1), short, CONTENT)


def test_the_largest_values_and_one_byte_more(pair: crypto.KeyPair) -> None:
    largest = bytes(crypto.MAX_SEALED_CONTENT)
    sealed = crypto.seal(pair.public, largest, PACKET)
    assert crypto.unseal(pair, sealed, PACKET) == largest
    with pytest.raises(crypto.NotOpened):
        crypto.unseal(pair, sealed + b"\0", PACKET)
    with pytest.raises(ValueError, match="max"):
        crypto.seal(pair.public, largest + b"\0", PACKET)

    largest = bytes(crypto.MAX_CONTENT)
    locked = crypto.lock(key(1), largest, RESULT)
    assert crypto.open_locked(key(1), locked, RESULT) == largest
    with pytest.raises(crypto.NotOpened):
        crypto.open_locked(key(1), locked + b"\0", RESULT)
    with pytest.raises(ValueError, match="max"):
        crypto.lock(key(1), largest + b"\0", RESULT)


def test_a_bound_number_has_its_limits() -> None:
    assert replace(OUTPUT, number=2**31 - 1).check_data()
    with pytest.raises(ValueError, match="negative"):
        replace(OUTPUT, number=-1).check_data()
    with pytest.raises(OverflowError):
        replace(OUTPUT, number=2**31).check_data()


# --- Streams


@pytest.mark.parametrize("size", [0, 1, FIRST, FIRST + 1, FIRST + NEXT, FIRST + NEXT + 1])
def test_a_stream_has_the_size_that_is_known_before(size: int) -> None:
    locked = lock_stream(key(1), content(size), CONTENT)

    assert len(locked) == crypto.stream_size(size)
    assert open_stream(key(1), locked, CONTENT) == content(size)


def opened_before_the_fault(envelope: bytes) -> bytes:
    target = Bytes()
    with pytest.raises(crypto.NotOpened):
        crypto.open_stream(key(1), Bytes(envelope), target, CONTENT)
    return bytes(target.data)


def test_a_damaged_stream_gives_only_its_good_parts() -> None:
    text = content(FIRST + NEXT + 100)
    whole = lock_stream(key(1), text, CONTENT)
    first, second, third = BEFORE_PARTS + PART, BEFORE_PARTS + 2 * PART, len(whole)

    cut = opened_before_the_fault(whole[:second])
    in_a_part = opened_before_the_fault(whole[: third - 1])
    longer = opened_before_the_fault(whole + b"\0")
    changed_part = opened_before_the_fault(flipped(whole, first + 5))
    exchanged = opened_before_the_fault(
        whole[:BEFORE_PARTS] + whole[first:second] + whole[BEFORE_PARTS:first] + whole[second:]
    )

    assert text.startswith(cut)
    assert len(cut) <= FIRST + NEXT
    assert text.startswith(in_a_part)
    assert len(in_a_part) <= FIRST + NEXT
    assert text.startswith(longer)
    assert len(longer) <= FIRST + NEXT
    assert text.startswith(changed_part)
    assert len(changed_part) <= FIRST
    assert exchanged == b""


def test_exchanged_parts_of_the_same_size_do_not_open() -> None:
    text = content(FIRST + 2 * NEXT + 100)
    whole = lock_stream(key(1), text, CONTENT)
    ends = [BEFORE_PARTS + number * PART for number in range(1, 4)]
    second, third = whole[ends[0] : ends[1]], whole[ends[1] : ends[2]]

    opened = opened_before_the_fault(whole[: ends[0]] + third + second + whole[ends[2] :])

    assert text.startswith(opened)
    assert len(opened) <= FIRST


@pytest.mark.parametrize("size", [FIRST, FIRST + NEXT])
@pytest.mark.parametrize("more", [1, 16, 17, PART])
def test_bytes_after_a_full_last_part_are_found(size: int, more: int) -> None:
    """Tink for Python does not look for them, so crypto.py compares the size."""
    whole = lock_stream(key(1), content(size), CONTENT)

    opened_before_the_fault(whole + bytes(more))


# --- A source or a target that fails


@pytest.mark.parametrize("fails_after", [0, 1_000, FIRST - 1, FIRST, FIRST + 1, FIRST + NEXT])
def test_a_failed_source_never_leaves_a_stream_that_opens(fails_after: int) -> None:
    source = Bytes(content(FIRST + NEXT + 100), fails_after)
    target = Bytes()

    with pytest.raises(OSError, match="TEST-fault"):
        crypto.lock_stream(key(1), source, target, CONTENT)

    opened_before_the_fault(bytes(target.data))


@pytest.mark.parametrize("fails_after", [2, 42, 1_000, PART, PART + 2, 2 * PART])
def test_a_failed_target_is_reported(fails_after: int) -> None:
    target = Bytes(b"", fails_after)

    with pytest.raises(OSError, match="TEST-fault"):
        crypto.lock_stream(key(1), Bytes(content(FIRST + NEXT + 100)), target, CONTENT)

    opened_before_the_fault(bytes(target.data))


@pytest.mark.parametrize("fails_after", [0, 2, 10, PART, 2 * PART])
def test_a_failed_source_of_a_locked_stream_is_no_wrong_stream(fails_after: int) -> None:
    """The caller must see a lost connection, and not a damaged file."""
    whole = lock_stream(key(1), content(FIRST + NEXT + 100), CONTENT)

    with pytest.raises(OSError, match="TEST-fault"):
        crypto.open_stream(key(1), Bytes(whole, fails_after), Bytes(), CONTENT)


def test_a_failed_target_of_an_opened_stream_is_reported() -> None:
    whole = lock_stream(key(1), content(1_000), CONTENT)

    with pytest.raises(OSError, match="TEST-fault"):
        crypto.open_stream(key(1), Bytes(whole), Bytes(b"", 500), CONTENT)
