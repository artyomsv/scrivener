"""The calls of the sandbox to its gateway (part 04, section 8). Nothing else opens a connection."""

import base64
import json
import re
import ssl
import time
from collections.abc import Callable
from http.client import HTTPException, HTTPResponse, HTTPSConnection
from typing import BinaryIO
from urllib.parse import urlsplit
from uuid import UUID

from docproc.crypto import Readable
from docproc.packet import Answer

# The pauses between the tries of one call. The last one is used again and again.
PAUSES = (1, 2, 4, 8, 16, 30)
# So long a call goes on without any connection (part 04, section 23).
WITHOUT_GATEWAY = 120
# For one step on the network, not for a whole call. The gateway ends a call after 10 minutes.
STEP_TIME = 120

_MAX_KEY_ANSWER = 6 * 1024 * 1024
_MAX_PROBLEM = 64 * 1024
_CHUNK = 65_536
_URL = re.compile(r"https://[A-Za-z0-9.-]+(?::[0-9]{1,5})?")
_LENGTH = re.compile(r"[0-9]{1,18}")
_RESULT = "/job/v1/result"
_BYTES = {"Content-Type": "application/octet-stream"}


class WrongGateway(Exception):
    """The certificate is not the one of our unit. Nothing was sent to this gateway."""


class GatewayGone(Exception):
    """No connection for too long. The unit has no gateway any more."""


class BadAnswer(Exception):
    """An answer that breaks our contract."""


class WrongSize(Exception):
    """The locked input is shorter or longer than it was made, so it cannot open."""


class Refused(Exception):
    """An answer that no new try changes."""

    def __init__(self, status: int, code: str) -> None:
        super().__init__(f"{status} {code}")
        self.status = status
        self.code = code


class _Unavailable(Exception):
    """503: the gateway is there, but the service, the storage or the database is not."""


class _Lost(Exception):
    """The connection failed. A fault of our own files is something else, and has no new try."""


class _NotReached(_Lost):
    """There was no connection at all."""


class _Whole:
    """The body of an answer. The library is silent when the connection ends too early."""

    def __init__(self, response: HTTPResponse, length: int) -> None:
        self._response = response
        self._missing = length

    def read(self, size: int = -1) -> bytes:
        wanted = self._missing if size < 0 else min(size, self._missing)
        try:
            data = self._response.read(wanted)
        except (OSError, HTTPException) as error:
            raise _Lost from error
        if len(data) < wanted:
            raise _Lost
        self._missing -= len(data)
        return data


class Channel:
    def __init__(self, url: str, certificate: str, pause: Callable[[float], None] = time.sleep):
        if not _URL.fullmatch(url):
            raise ValueError("The address of the gateway is not https://host:port")
        address = urlsplit(url)
        self._host = address.hostname or ""
        self._port = address.port or 443
        self._certificate = ssl.PEM_cert_to_DER_cert(certificate.strip())
        self._pause = pause
        self._results = 0
        # This context knows no CA of the system. It checks the certificate and the name.
        self._tls = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        self._tls.minimum_version = ssl.TLSVersion.TLSv1_3
        self._tls.load_verify_locations(cadata=self._certificate)

    # --- The four calls

    def ask_packet(self, public_key: bytes) -> Answer:
        key = base64.urlsafe_b64encode(public_key).rstrip(b"=").decode()
        body = json.dumps({"publicKey": key}).encode()
        headers = {"Content-Type": "application/json"}

        def read(response: HTTPResponse) -> bytes:
            length = _length(response)
            if length > _MAX_KEY_ANSWER:
                raise BadAnswer("The answer to the key is too large")
            return _read_all(_Whole(response, length))

        return _answer(self._call("POST", "/job/v1/key", body, headers, 200, read))

    def get_input[T](self, number: int, size: int, use: Callable[[Readable], T]) -> T:
        """Gives the locked bytes to "use". After a lost connection "use" starts again."""

        def read(response: HTTPResponse) -> T:
            if _length(response) != size:
                raise WrongSize
            return use(_Whole(response, size))

        return self._call("GET", f"/job/v1/inputs/{number}", None, {}, 200, read)

    def put_output(self, number: int, locked: BinaryIO, size: int) -> None:
        headers = {**_BYTES, "Content-Length": str(size)}
        path = f"/job/v1/outputs/{number}"
        self._call("PUT", path, locked, headers, 204, _nothing)

    def send_result(self, locked: bytes, outputs: int) -> None:
        headers = {**_BYTES, "X-Docvault-End": "ok", "X-Docvault-Outputs": str(outputs)}
        self._end(locked, headers)

    def send_failure(self, code: str) -> None:
        self._end(b"", {**_BYTES, "X-Docvault-End": code})

    def _end(self, body: bytes, headers: dict[str, str]) -> None:
        try:
            self._call("POST", _RESULT, body, headers, 204, _nothing)
        except Refused as refused:
            # An earlier try arrived, but its answer was lost.
            if refused.code != "result_exists" or self._results < 2:
                raise

    # --- One call with its tries

    def _call[T](
        self,
        method: str,
        path: str,
        body: bytes | BinaryIO | None,
        headers: dict[str, str],
        status: int,
        read: Callable[[HTTPResponse], T],
    ) -> T:
        alone_since: float | None = None
        tries = 0
        while True:
            begun = time.monotonic()
            try:
                return self._try(method, path, body, headers, status, read)
            except _NotReached as error:
                alone_since = begun if alone_since is None else alone_since
                if time.monotonic() - alone_since >= WITHOUT_GATEWAY:
                    raise GatewayGone from error
            except (_Unavailable, _Lost):
                alone_since = None
            self._pause(PAUSES[min(tries, len(PAUSES) - 1)])
            tries += 1

    def _try[T](
        self,
        method: str,
        path: str,
        body: bytes | BinaryIO | None,
        headers: dict[str, str],
        status: int,
        read: Callable[[HTTPResponse], T],
    ) -> T:
        # nosemgrep: python.lang.security.audit.httpsconnection-detected.httpsconnection-detected our own TLS context
        connection = HTTPSConnection(self._host, self._port, timeout=STEP_TIME, context=self._tls)
        # Without this, the library opens a new connection by itself, and nobody checks it.
        connection.auto_open = 0
        try:
            self._connect(connection)
            if body is not None and not isinstance(body, bytes):
                body.seek(0)
            if path == _RESULT:
                self._results += 1
            response = _send(connection, method, path, body, headers)
            if response.status == status:
                return read(response)
            if response.status == 503:
                raise _Unavailable
            raise Refused(response.status, _code(response))
        finally:
            connection.close()

    def _connect(self, connection: HTTPSConnection) -> None:
        """Only the certificate of our unit is good, also when it signed another one."""
        try:
            connection.connect()
        except ssl.SSLCertVerificationError as error:
            raise WrongGateway from error
        except (OSError, HTTPException) as error:
            raise _NotReached from error
        if connection.sock.getpeercert(binary_form=True) != self._certificate:
            raise WrongGateway


def _send(
    connection: HTTPSConnection,
    method: str,
    path: str,
    body: bytes | BinaryIO | None,
    headers: dict[str, str],
) -> HTTPResponse:
    """The gateway can answer and close before it has read a large body.

    Then the sending fails, but the answer is there. Without one, "getresponse" fails too.
    """
    try:
        try:
            connection.request(method, path, body, headers)
        except TimeoutError:
            raise
        except OSError:
            pass
        return connection.getresponse()
    except (OSError, HTTPException) as error:
        raise _Lost from error


# --- Reading of answers


def _nothing(response: HTTPResponse) -> None:
    del response


def _read_all(source: _Whole) -> bytes:
    parts = []
    while part := source.read(_CHUNK):
        parts.append(part)
    return b"".join(parts)


def _length(response: HTTPResponse) -> int:
    text = response.headers.get("Content-Length", "")
    if not _LENGTH.fullmatch(text):
        raise BadAnswer("An answer without its size")
    return int(text)


def _code(response: HTTPResponse) -> str:
    """The status decides. The code is empty when the body is not our form."""
    try:
        code = json.loads(response.read(_MAX_PROBLEM))["code"]
    except (OSError, HTTPException, ValueError, KeyError, TypeError, RecursionError):
        return ""
    return code if isinstance(code, str) else ""


def _answer(text: bytes) -> Answer:
    try:
        value = json.loads(text)
        if value.keys() != {"jobId", "attempt", "vaultId", "sealedPacket"}:
            raise BadAnswer("The answer to the key has other fields")
        attempt = value["attempt"]
        if type(attempt) is not int or not 1 <= attempt < 2**31:
            raise BadAnswer("The attempt is no number of our form")
        return Answer(
            job_id=UUID(value["jobId"]),
            attempt=attempt,
            vault_id=UUID(value["vaultId"]),
            sealed_packet=base64.b64decode(value["sealedPacket"], validate=True),
        )
    except (ValueError, TypeError, AttributeError, RecursionError) as error:
        raise BadAnswer("The answer to the key is not of our form") from error
