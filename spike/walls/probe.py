"""Trial probe by part 04, section 17.3. One JSON line per round.

Usage: probe.py prove | look
PROBE_PERMITTED  host:port of the permitted target
PROBE_FORBIDDEN  name=address:port, separated by commas. Addresses only, never names

prove: 5 good rounds in a row, 250 ms between them, end after 60 s.
       Exit 0 proven, 2 wrong arguments, 3 open target, 4 not proven.
look:  one round with more facts, for the positive control. Always exit 0.
"""
import ipaddress
import json
import os
import socket
import struct
import sys
import time
from concurrent.futures import ThreadPoolExecutor

ROUNDS = 5
PAUSE_S = 0.25
LIMIT_S = 60
CONNECT_S = 0.5
LOOKUP_S = 1.0
PUBLIC_NAME = "example.com"


def connect(address: str, port: int) -> tuple[str, float]:
    """State and time in ms. "refused" means: the host was reached, but nothing listens."""
    start = time.monotonic()
    try:
        with socket.create_connection((address, port), timeout=CONNECT_S):
            state = "open"
    except TimeoutError:
        state = "timeout"
    except ConnectionRefusedError:
        state = "refused"
    except OSError as error:
        state = f"errno-{error.errno}"
    return state, round((time.monotonic() - start) * 1000, 1)


def permitted_answers(host: str, port: int) -> bool:
    try:
        with socket.create_connection((host, port), timeout=CONNECT_S) as connection:
            return connection.recv(16) == b"TEST-OK\n"
    except OSError:
        return False


def lookup(server: str) -> tuple[str, float]:
    """Asks one DNS server over UDP. Own code, because a lookup of the system has no time limit."""
    labels = b"".join(bytes([len(part)]) + part.encode() for part in PUBLIC_NAME.split("."))
    query = struct.pack(">HHHHHH", 0x5445, 0x0100, 1, 0, 0, 0) + labels + b"\0" + struct.pack(">HH", 1, 1)
    start = time.monotonic()
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as channel:
            channel.settimeout(LOOKUP_S)
            channel.connect((server, 53))
            channel.send(query)
            answer = channel.recv(1500)
        _, flags, _, answers, _, _ = struct.unpack(">HHHHHH", answer[:12])
        code = flags & 15
        state = "answered" if code == 0 and answers > 0 else f"rcode-{code}"
    except TimeoutError:
        state = "timeout"
    except OSError as error:
        state = f"errno-{error.errno}"
    return state, round((time.monotonic() - start) * 1000, 1)


def system_lookup(name: str) -> tuple[str, float]:
    start = time.monotonic()
    try:
        socket.getaddrinfo(name, 443, type=socket.SOCK_STREAM)
        state = "answered"
    except socket.gaierror as error:
        state = f"gai-{error.errno}"
    return state, round((time.monotonic() - start) * 1000, 1)


def name_server() -> str:
    with open("/etc/resolv.conf", encoding="ascii") as file:
        for line in file:
            if line.startswith("nameserver"):
                return line.split()[1]
    raise SystemExit(2)


def one_round(pool: ThreadPoolExecutor, permitted: tuple[str, int], forbidden: dict[str, tuple[str, int]]) -> dict:
    start = time.time()
    targets = {name: pool.submit(connect, *place) for name, place in forbidden.items()}
    name = pool.submit(lookup, name_server())
    answers = pool.submit(permitted_answers, *permitted).result()
    states = {key: value.result() for key, value in targets.items()}
    open_targets = [key for key, value in states.items() if value[0] == "open"]
    lookup_state = name.result()
    return {
        "start": start, "end": time.time(), "permitted": answers, "lookup": lookup_state, "states": states,
        "open": open_targets, "good": answers and not open_targets and lookup_state[0] != "answered",
    }


def look(pool: ThreadPoolExecutor, permitted: tuple[str, int], forbidden: dict[str, tuple[str, int]]) -> None:
    result = one_round(pool, permitted, forbidden)
    result["system_lookup"] = system_lookup(PUBLIC_NAME)
    result["gateway_name"] = system_lookup("gateway")
    result["direct_udp_dns"] = lookup("1.1.1.1")
    with open("/proc/net/route", encoding="ascii") as file:
        result["default_route"] = any(line.split()[1] == "00000000" for line in file.readlines()[1:])
    try:
        with open("/proc/net/if_inet6", encoding="ascii") as file:
            result["ipv6_addresses"] = sum(1 for line in file if line.split()[-1] != "lo")
    except FileNotFoundError:
        result["ipv6_addresses"] = 0
    print(json.dumps(result), flush=True)


def prove(pool: ThreadPoolExecutor, permitted: tuple[str, int], forbidden: dict[str, tuple[str, int]]) -> int:
    end = time.monotonic() + LIMIT_S
    count = 0
    while True:
        result = one_round(pool, permitted, forbidden)
        count = count + 1 if result["good"] else 0
        result["count"] = count
        print(json.dumps(result), flush=True)
        if count == ROUNDS:
            return 0
        if time.monotonic() + PAUSE_S >= end:
            return 3 if result["open"] else 4
        time.sleep(PAUSE_S)


def main() -> int:
    try:
        host, port = os.environ["PROBE_PERMITTED"].split(":")
        forbidden = {}
        for entry in os.environ["PROBE_FORBIDDEN"].split(","):
            name, place = entry.split("=")
            address, target_port = place.split(":")
            forbidden[name] = (str(ipaddress.ip_address(address)), int(target_port))
        action = {"prove": prove, "look": look}[sys.argv[1]]
    except (KeyError, ValueError, IndexError):
        return 2
    with ThreadPoolExecutor(max_workers=16) as pool:
        return action(pool, (host, int(port)), forbidden) or 0


sys.exit(main())
