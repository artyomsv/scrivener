"""T-JOB-10: what the schema of the packet cannot say, and docproc checks itself."""

import json
from dataclasses import replace
from typing import Any
from uuid import UUID

import pytest

from docproc.contract import Contract
from docproc.crypto import ContentContext
from docproc.packet import Answer, PacketInvalid, forget, read_packet
from tests.samples import DATA_KEY, JOB_ID, OBJECT_ID, OUTPUT_KEY, RESULT_KEY, VAULT_ID, packet

ANSWER = Answer(JOB_ID, 1, VAULT_ID, b"")


def text(value: dict[str, Any]) -> bytes:
    return json.dumps(value).encode()


@pytest.mark.parametrize("kind", ["SCAN", "OCR"])
def test_a_good_packet(contract: Contract, kind: str) -> None:
    read = read_packet(text(packet(kind)), ANSWER, contract)

    assert (read.job_id, read.vault_id, read.attempt, read.type) == (JOB_ID, VAULT_ID, 1, kind)
    assert (bytes(read.result_key), bytes(read.output_key)) == (RESULT_KEY, OUTPUT_KEY)
    assert read.limits.max_outputs == 41
    (one,) = read.inputs
    assert (one.number, bytes(one.key), one.size) == (1, DATA_KEY, 9)
    assert one.pages is None
    assert one.context == ContentContext(VAULT_ID, "stored_object", OBJECT_ID, "content", 1)


def test_no_text_of_a_packet_shows_a_key(contract: Contract) -> None:
    read = read_packet(text(packet()), ANSWER, contract)

    for secret in (DATA_KEY, RESULT_KEY, OUTPUT_KEY):
        assert str(bytearray(secret)) not in repr(read)


@pytest.mark.parametrize(
    "answer",
    [
        replace(ANSWER, job_id=UUID(int=1)),
        replace(ANSWER, vault_id=UUID(int=1)),
        replace(ANSWER, attempt=2),
    ],
)
def test_a_packet_of_another_job_is_refused(contract: Contract, answer: Answer) -> None:
    with pytest.raises(PacketInvalid, match="another job"):
        read_packet(text(packet()), answer, contract)


def test_the_inputs_have_no_gap(contract: Contract) -> None:
    value = packet()
    value["inputs"][0]["number"] = 2

    with pytest.raises(PacketInvalid, match="gap"):
        read_packet(text(value), ANSWER, contract)


def test_an_unknown_format_version_of_an_input_is_refused(contract: Contract) -> None:
    value = packet()
    value["inputs"][0]["formatVersion"] = 2

    with pytest.raises(PacketInvalid, match="format version"):
        read_packet(text(value), ANSWER, contract)


def test_a_fault_never_holds_a_value(contract: Contract) -> None:
    with pytest.raises(PacketInvalid) as refused:
        read_packet(text(packet() | {"CANARY-name": "CANARY-value"}), ANSWER, contract)

    assert "CANARY" not in str(refused.value)


@pytest.mark.parametrize(
    "broken",
    [
        b"",
        b"TEST",
        b"[]",
        b"\xff\xfe",
        text(packet()).replace(b'"attempt": 1', b'"attempt": 1.0'),
        text(packet()).replace(b'"attempt": 1', b'"attempt": NaN'),
        text(packet()).replace(b'"attempt": 1', b'"attempt": 1, "attempt": 1'),
        b"[" * 200_000,
    ],
    ids=["empty", "no JSON", "a list", "no UTF-8", "a fraction", "NaN", "a double name", "deep"],
)
def test_another_text_is_refused(contract: Contract, broken: bytes) -> None:
    assert broken != text(packet())
    with pytest.raises(PacketInvalid):
        read_packet(broken, ANSWER, contract)


def test_a_forgotten_key_is_zero() -> None:
    key = bytearray(DATA_KEY)

    forget(key)

    assert key == bytes(32)
