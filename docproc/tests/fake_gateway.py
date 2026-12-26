"""Stands for the gateway with the service behind it. It keeps what arrives.

"ci/test-images.sh" also starts this file in the image, so it needs nothing but docproc.
"""

import base64
import json
import ssl
from collections.abc import Callable
from dataclasses import dataclass, field
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Thread
from typing import Any, Self
from uuid import UUID

from docproc import crypto


@dataclass(frozen=True)
class Call:
    line: str
    headers: dict[str, str]
    body: bytes


@dataclass(frozen=True)
class Reply:
    """An answer. "cut" sends so many bytes less than the length says and ends the connection."""

    status: int
    body: bytes = b""
    cut: int = 0
    headers: dict[str, str] = field(default_factory=dict)


def problem(status: int, code: str) -> Reply:
    return Reply(status, json.dumps({"type": "about:blank", "code": code}).encode())


# None ends the connection without an answer.
type Answering = Callable[[Call], Reply | None]


class Service:
    """The good answers of the service for one packet, and faults that come before them."""

    def __init__(self, packet: dict[str, Any], files: dict[int, bytes]) -> None:
        self.packet = packet
        self.files = files
        self.faults: dict[str, list[Reply | None]] = {}
        self.outputs: dict[int, bytes] = {}
        self.end: Call | None = None

    def __call__(self, call: Call) -> Reply | None:
        waiting = self.faults.get(call.line)
        if waiting:
            return waiting.pop(0)
        method, path = call.line.split(" ")
        number = path.rsplit("/", 1)[1]
        if method == "GET":
            return Reply(200, self.files[int(number)])
        if method == "PUT":
            self.outputs[int(number)] = call.body
            return Reply(204)
        if number == "key":
            return Reply(200, self._answer(json.loads(call.body)["publicKey"]))
        if self.end is not None:
            return problem(409, "result_exists")
        self.end = call
        return Reply(204)

    def _answer(self, public_key: str) -> bytes:
        ids = {name: self.packet[name] for name in ("jobId", "attempt", "vaultId")}
        vault_id, job_id = UUID(ids["vaultId"]), UUID(ids["jobId"])
        context = crypto.JobPacketContext(vault_id, job_id, ids["attempt"], "")
        public = base64.urlsafe_b64decode(public_key + "=")
        sealed = crypto.seal(public, json.dumps(self.packet).encode(), context)
        return json.dumps(ids | {"sealedPacket": base64.b64encode(sealed).decode()}).encode()


class FakeGateway:
    def __init__(
        self,
        certificate: Path,
        key: Path,
        answer: Answering,
        address: tuple[str, int] = ("127.0.0.1", 0),
    ) -> None:
        self.calls: list[Call] = []
        self.handshakes = 0
        self.failed_handshakes = 0
        # The real gateway can answer and close before it has read a large body.
        self.reads_bodies = True
        self._answer = answer
        tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        tls.load_cert_chain(certificate, key)
        self._server = _Server(address, self, tls)
        self._thread = Thread(target=self._server.serve_forever, args=(0.05,), daemon=True)

    @property
    def url(self) -> str:
        return f"https://localhost:{self._server.server_address[1]}"

    @property
    def lines(self) -> list[str]:
        return [call.line for call in self.calls]

    def answer(self, call: Call) -> Reply | None:
        self.calls.append(call)
        return self._answer(call)

    def __enter__(self) -> Self:
        self._thread.start()
        return self

    def __exit__(self, *_: object) -> None:
        """Waits for the running calls, so a test sees all that arrived."""
        self._server.shutdown()
        self._server.server_close()


class _Server(ThreadingHTTPServer):
    daemon_threads = False

    def __init__(self, address: tuple[str, int], gateway: FakeGateway, tls: ssl.SSLContext) -> None:
        self.gateway = gateway
        self._tls = tls
        super().__init__(address, _Handler)

    def finish_request(self, request: Any, client_address: Any) -> None:
        request.settimeout(30)
        try:
            secured = self._tls.wrap_socket(request, server_side=True)
        except OSError:
            self.gateway.failed_handshakes += 1
            return
        self.gateway.handshakes += 1
        with secured:
            super().finish_request(secured, client_address)

    def handle_error(self, request: Any, client_address: Any) -> None:
        """A client that goes away is no fault here."""


class _Handler(BaseHTTPRequestHandler):
    server: _Server
    # Each answer leaves at once. Else the system can hold it back, and a close with unread bytes
    # drops it.
    disable_nagle_algorithm = True

    def _handle(self) -> None:
        length = int(self.headers.get("Content-Length", "0"))
        length = length if self.server.gateway.reads_bodies else 0
        call = Call(f"{self.command} {self.path}", dict(self.headers), self.rfile.read(length))
        reply = self.server.gateway.answer(call)
        self.close_connection = True
        if reply is None:
            return
        self.send_response(reply.status)
        for name, value in reply.headers.items():
            self.send_header(name, value)
        if reply.status != 204 and "Content-Length" not in reply.headers:
            self.send_header("Content-Length", str(len(reply.body)))
        self.end_headers()
        self.wfile.write(reply.body[: len(reply.body) - reply.cut])

    do_GET = do_POST = do_PUT = _handle

    def log_message(self, format: str, *args: Any) -> None:
        """Nothing: the test reads the list of calls."""
