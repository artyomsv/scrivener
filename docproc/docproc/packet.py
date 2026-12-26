"""Reads the job packet (part 04, section 10) into values with a type."""

import base64
import binascii
import json
from collections.abc import Mapping
from dataclasses import dataclass, field
from typing import Any
from uuid import UUID

from docproc.contract import Contract
from docproc.crypto import FORMAT_VERSION, KEY_SIZE, ContentContext


class PacketInvalid(Exception):
    """The packet breaks a rule. The text never holds a value of the packet."""


@dataclass(frozen=True)
class Answer:
    """The answer to the public key. Nobody trusts the IDs: with a wrong one nothing opens."""

    job_id: UUID
    attempt: int
    vault_id: UUID
    sealed_packet: bytes = field(repr=False)


@dataclass(frozen=True)
class Input:
    """One file of the job, locked as a stream. "size" is the real one, without the padding."""

    number: int
    kind: str
    key: bytearray = field(repr=False)
    context: ContentContext
    size: int
    sha256: str | None
    pages: tuple[int, int] | None


@dataclass(frozen=True)
class Limits:
    max_outputs: int
    max_output_bytes: int
    max_result_bytes: int
    page_timeout_seconds: int
    max_page_pixels: int
    image_side: int


@dataclass(frozen=True)
class Packet:
    job_id: UUID
    vault_id: UUID
    attempt: int
    type: str
    deadline_seconds: int
    result_key: bytearray = field(repr=False)
    output_key: bytearray = field(repr=False)
    inputs: tuple[Input, ...]
    limits: Limits
    work: Mapping[str, Any] = field(repr=False)


def read_packet(text: bytes, answer: Answer, contract: Contract) -> Packet:
    value = _json(text)
    faults = contract.faults("packet.schema.json", value)
    if faults:
        # A fault names a keyword and a place, and the place can hold an unknown name.
        raise PacketInvalid(f"{len(faults)} faults of the schema")
    job_id, vault_id = UUID(value["jobId"]), UUID(value["vaultId"])
    if (job_id, vault_id, value["attempt"]) != (answer.job_id, answer.vault_id, answer.attempt):
        raise PacketInvalid("The packet is of another job than the answer")
    if [one["number"] for one in value["inputs"]] != list(range(1, len(value["inputs"]) + 1)):
        raise PacketInvalid("The inputs are not numbered from 1 without a gap")
    return Packet(
        job_id=job_id,
        vault_id=vault_id,
        attempt=value["attempt"],
        type=value["type"],
        deadline_seconds=value["deadlineSeconds"],
        result_key=_key(value["resultKey"]),
        output_key=_key(value["outputKey"]),
        inputs=tuple(_input(one, vault_id) for one in value["inputs"]),
        limits=_limits(value["limits"]),
        work=value["work"],
    )


def _json(text: bytes) -> Any:
    """Refuses a double name, and each number that is not whole: no field of a packet has one."""
    try:
        return json.loads(
            text.decode("utf-8"),
            object_pairs_hook=_object,
            parse_float=_refuse,
            parse_constant=_refuse,
        )
    except (ValueError, RecursionError) as error:
        raise PacketInvalid("The packet is no JSON text of our form") from error


def _object(pairs: list[tuple[str, Any]]) -> dict[str, Any]:
    value = dict(pairs)
    if len(value) != len(pairs):
        raise ValueError("A name is there two times")
    return value


def _refuse(number: str) -> Any:
    raise ValueError(f"No whole number, but a text of {len(number)} signs")


def _key(text: str) -> bytearray:
    """A bytearray, so that "forget" can write zeros into it."""
    try:
        key = base64.b64decode(text + "=", altchars=b"-_", validate=True)
    except binascii.Error as error:
        raise PacketInvalid("A key is no base64url") from error
    if len(key) != KEY_SIZE:
        raise PacketInvalid("A key has another size")
    return bytearray(key)


def forget(key: bytearray) -> None:
    """As well as Python permits: copies can be in the memory of the JSON reader and of Tink."""
    key[:] = bytes(len(key))


def _input(value: Mapping[str, Any], vault_id: UUID) -> Input:
    if value["lock"] != "STREAM":
        # Only a corpus release has no lock, and no job of this program reads one.
        raise PacketInvalid("An input without a lock")
    if value["formatVersion"] != FORMAT_VERSION:
        raise PacketInvalid("An input with an unknown format version")
    return Input(
        number=value["number"],
        kind=value["kind"],
        key=_key(value["dataKey"]),
        context=ContentContext(
            vault_id=vault_id,
            record_type=value["recordType"],
            record_id=UUID(value["recordId"]),
            part=value["part"],
            record_version=value["recordVersion"],
        ),
        size=value["sizeBytes"],
        sha256=value.get("sha256"),
        pages=_pages(value.get("pages")),
    )


def _pages(value: Mapping[str, int] | None) -> tuple[int, int] | None:
    if value is None:
        return None
    if value["firstPage"] > value["lastPage"]:
        raise PacketInvalid("The first page comes after the last one")
    return value["firstPage"], value["lastPage"]


def _limits(value: Mapping[str, int]) -> Limits:
    return Limits(
        max_outputs=value["maxOutputs"],
        max_output_bytes=value["maxOutputBytes"],
        max_result_bytes=value["maxResultBytes"],
        page_timeout_seconds=value["pageTimeoutSeconds"],
        max_page_pixels=value["maxPagePixels"],
        image_side=value["imageSide"],
    )
