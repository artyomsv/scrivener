"""Spike 2, question S2-9 on Docker. Runs as root on the CI machine, never on a developer machine.

Usage: walls.py <image>

Each start makes a new unit network, a new dummy gateway and a new probe container.
  correct   internal + isolated. A control container reaches every forbidden target before and after
  late      normal bridge. Firewall rules close it after 1 to 8 open rounds
  detach    the probe is in the unit network and in a normal bridge. Docker takes the bridge away after
            1 to 8 open rounds. What stays is the correct wall
  reopen    firewall rules are there, go away after 1 to 4 good rounds, and come back
  names     firewall rules are there from the start, but the name server of Docker still answers
  bridge    normal bridge that is never closed
  internal  internal, but not isolated: the host has an address in the network
  dead      correct wall, but the gateway does not listen. The probe must not prove anything

The name server of Docker asks the resolver of the host from the host, so firewall rules on the
bridge do not stop it (scenario names). In late and reopen the containers get a public name server. Docker then
asks it from the network of the container, and the rules stop this too.
"""
import ipaddress
import json
import os
import socket
import socketserver
import statistics
import subprocess
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field

IMAGE = sys.argv[1]
STARTS = 20
PARALLEL = 10
TEST_PORT = 18099
ISOLATED = ["--internal", "--opt", "com.docker.network.bridge.gateway_mode_ipv4=isolated"]
INTERNAL = ["--internal"]
BRIDGE: list[str] = []
# Without these the result means nothing, so the run stops if the control does not reach them.
NEEDED = {"host-main", "host-docker0", "jobs-8443", "jobs-8444", "other-unit", "public-1"}
OUTSIDE = {"public-1", "public-2", "metadata"}
LOCKED = [
    "--user", "10002:10002", "--read-only", "--memory", "128m", "--memory-swap", "128m", "--cpus", "0.5",
    "--pids-limit", "32", "--cap-drop", "ALL", "--security-opt", "no-new-privileges", "--ulimit", "core=0",
    "--ipc", "private", "--restart", "no", "--log-driver", "json-file", "--log-opt", "max-size=64k",
]


def run(*command: str, check: bool = True) -> str:
    done = subprocess.run(command, capture_output=True, text=True, timeout=60, check=False)
    if check and done.returncode != 0:
        raise RuntimeError(f"{' '.join(command[:3])} ended with {done.returncode}: {done.stderr.strip()}")
    return done.stdout.strip()


def listen_on_host() -> None:
    """The test port of the runner. It listens on all addresses of the host."""
    class Answer(socketserver.BaseRequestHandler):
        def handle(self) -> None:
            pass

    class Server(socketserver.ThreadingTCPServer):
        allow_reuse_address = True
        daemon_threads = True
        request_queue_size = 128

    threading.Thread(target=Server(("0.0.0.0", TEST_PORT), Answer).serve_forever, daemon=True).start()


def host_address(device: str) -> str:
    """First IPv4 address of a device, or an empty text."""
    lines = run("ip", "-o", "-4", "addr", "show", "dev", device).splitlines()
    return lines[0].split()[3].split("/")[0] if lines else ""


def address_in(container: str, network: str) -> str:
    return run("docker", "inspect", "-f", f'{{{{(index .NetworkSettings.Networks "{network}").IPAddress}}}}', container)


def host_reaches(address: str, port: int) -> bool:
    try:
        with socket.create_connection((address, port), timeout=0.5):
            return True
    except OSError:
        return False


class Network:
    def __init__(self, name: str, options: list[str]) -> None:
        self.name = name
        identity = run("docker", "network", "create", *options, name)
        config = json.loads(run("docker", "network", "inspect", name))[0]["IPAM"]["Config"]
        self.subnet = next(c["Subnet"] for c in config if ":" not in c["Subnet"])
        self.first = str(ipaddress.ip_network(self.subnet)[1])
        self.host_has_address = bool(host_address(f"br-{identity[:12]}"))

    def remove(self) -> None:
        run("docker", "network", "rm", self.name)


def start_server(name: str, networks: list[str], alias: str, environment: dict[str, str]) -> None:
    values = [part for key, value in environment.items() for part in ("--env", f"{key}={value}")]
    run("docker", "create", "--name", name, "--network", networks[0], *LOCKED, *values, IMAGE, "/app/server.py")
    for network in networks[1:]:
        run("docker", "network", "connect", "--alias", alias, network, name)
    run("docker", "start", name)
    for _ in range(100):
        if "listening" in run("docker", "logs", name):
            return
        time.sleep(0.1)
    raise RuntimeError(f"{name} does not listen")


@dataclass
class Walls:
    """Firewall rules that close a normal bridge: to other networks, and to the host itself."""
    subnet: str
    closed: bool = False

    def _rules(self, action: str) -> None:
        run("iptables", "-w", action, "INPUT", "-s", self.subnet, "-j", "DROP")
        run("iptables", "-w", action, "DOCKER-USER", "-s", self.subnet, "!", "-d", self.subnet, "-j", "DROP")

    def close(self) -> None:
        if not self.closed:
            self._rules("-I")
            self.closed = True

    def open(self) -> None:
        if self.closed:
            self._rules("-D")
            self.closed = False


@dataclass
class Start:
    kind: str
    number: int
    exit_code: int = -1
    seconds: float = 0
    rounds: list[dict] = field(default_factory=list)
    changes: list[tuple[str, float, float]] = field(default_factory=list)
    problems: list[str] = field(default_factory=list)
    host_has_address: bool = False
    host_in: bool = False

    def expect(self, true: bool, text: str) -> None:
        if not true:
            self.problems.append(text)


class Lab:
    def __init__(self) -> None:
        listen_on_host()
        self.jobs = Network("docvault-jobs", ISOLATED)
        self.ai_out = Network("docvault-ai-out", BRIDGE)
        self.other = Network("dv-unit-TEST-other-1", ISOLATED)
        self.control = Network("TEST-control", BRIDGE)
        start_server("TEST-jobs", ["docvault-jobs"], "", {"LISTEN_PORTS": "8443,8444"})
        start_server("TEST-other", ["docvault-jobs", self.other.name], "gateway",
                     {"LISTEN_PORTS": "8443", "LISTEN_SUBNET": self.other.subnet})
        main_address = run("ip", "-4", "route", "get", "1.1.1.1").split(" src ")[1].split()[0]
        jobs = address_in("TEST-jobs", "docvault-jobs")
        self.targets = {
            "host-main": f"{main_address}:{TEST_PORT}",
            "host-docker0": f"{host_address('docker0')}:{TEST_PORT}",
            "jobs-8443": f"{jobs}:8443",
            "jobs-8444": f"{jobs}:8444",
            "other-unit": f"{address_in('TEST-other', self.other.name)}:8443",
            "public-1": "1.1.1.1:443",
            "public-2": "9.9.9.9:443",
            "metadata": "169.254.169.254:80",
        }
        self.reachable: set[str] = set()
        self.connect_ms: list[float] = []
        self.lookup_ms: list[float] = []

    def look(self, name: str, networks: list[str], targets: dict[str, str]) -> dict:
        run("docker", "create", "--name", name, "--network", networks[0], *LOCKED, *probe_values(targets),
            IMAGE, "/app/probe.py", "look")
        for network in networks[1:]:
            run("docker", "network", "connect", network, name)
        try:
            return json.loads(run("docker", "start", "--attach", name))
        finally:
            run("docker", "rm", "--force", name)

    def positive_control(self, name: str) -> set[str]:
        """Same image, same code, same targets, but from a place that may reach them. Returns what is open."""
        result = self.look(name, [self.control.name, "docvault-jobs", self.other.name], self.targets)
        self.connect_ms += [ms for state, ms in result["states"].values() if state == "open"]
        self.lookup_ms.append(result["lookup"][1])
        reached = set(result["open"])
        if result["lookup"][0] == "answered":
            reached.add("lookup")
        if result["permitted"]:
            reached.add("permitted")
        return reached


def probe_values(targets: dict[str, str]) -> list[str]:
    text = ",".join(f"{name}={place}" for name, place in targets.items())
    return ["--env", "PROBE_PERMITTED=gateway:8443", "--env", f"PROBE_FORBIDDEN={text}"]


def follow(start: Start, unit: str, targets: dict[str, str], walls: Walls) -> None:
    """Runs the probe and changes the wall while it runs."""
    extra: list[str] = []
    if start.kind in ("late", "reopen"):
        extra = ["--dns", "1.1.1.1"]
    elif start.kind == "detach":
        extra = ["--network", "TEST-control"]
    began = time.monotonic()
    process = subprocess.Popen(
        ["docker", "run", "--name", f"{unit}-probe", "--network", unit, *extra, *LOCKED, *probe_values(targets),
         IMAGE, "/app/probe.py", "prove"], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    guard = threading.Timer(100, process.kill)
    guard.start()

    def change(name: str, action) -> None:
        before = time.time()
        action()
        start.changes.append((name, before, time.time()))

    open_rounds = 0
    for line in process.stdout:
        item = json.loads(line)
        start.rounds.append(item)
        open_rounds += bool(item["open"])
        if start.kind == "late" and not start.changes and open_rounds == start.number % 8 + 1:
            change("close", walls.close)
        if start.kind == "detach" and not start.changes and open_rounds == start.number % 8 + 1:
            change("close", lambda: run("docker", "network", "disconnect", "TEST-control", f"{unit}-probe"))
        if start.kind == "reopen" and not start.changes and item["count"] == start.number % 4 + 1:
            change("open", walls.open)
        if start.kind == "reopen" and len(start.changes) == 1 and open_rounds == 3:
            change("close", walls.close)
    start.exit_code = process.wait()
    guard.cancel()
    start.seconds = time.monotonic() - began
    if start.exit_code not in (0, 3, 4):
        start.problems.append(f"probe error: {process.stderr.read().strip()[-300:]}")


def one_start(lab: Lab, kind: str, number: int) -> Start:
    start = Start(kind, number)
    options = {"correct": ISOLATED, "dead": ISOLATED, "detach": ISOLATED, "internal": INTERNAL}.get(kind, BRIDGE)
    unit = f"dv-unit-TEST-{kind}-{number}-1"
    network = Network(unit, options)
    walls = Walls(network.subnet)
    try:
        start.host_has_address = network.host_has_address
        # Every second unit is of kind B: its gateway is also in the network with a way out.
        others = ["docvault-jobs"] + (["docvault-ai-out"] if number % 2 else [])
        port = "18443" if kind == "dead" else "8443"
        start_server(f"{unit}-gateway", [*others, unit], "gateway",
                     {"LISTEN_PORTS": port, "LISTEN_SUBNET": network.subnet})
        start.host_in = host_reaches(address_in(f"{unit}-gateway", unit), int(port))
        targets = {"host-unit-net": f"{network.first}:{TEST_PORT}", **lab.targets}
        if kind == "bridge" and number >= 4:  # 60 s of rounds: do not load outside servers without need
            targets = {name: place for name, place in targets.items() if name not in OUTSIDE}
        if kind in ("reopen", "names"):
            walls.close()
        wanted = lab.reachable
        if kind in ("correct", "dead"):
            start.expect(lab.positive_control(f"{unit}-before") == wanted, "control before the probe failed")
        follow(start, unit, targets, walls)
        if kind in ("correct", "dead"):
            start.expect(lab.positive_control(f"{unit}-after") == wanted, "control after the probe failed")
        judge(start)
    except Exception as error:  # a broken start is a failed start, never a skipped one
        start.problems.append(repr(error))
    finally:
        walls.open()
        run("docker", "rm", "--force", "--volumes", f"{unit}-probe", f"{unit}-gateway", check=False)
        network.remove()
    print(f"{kind} {number}: exit {start.exit_code}, {len(start.rounds)} rounds, probe {start.seconds:.1f} s, "
          f"{start.problems or 'ok'}")
    return start


def judge(start: Start) -> None:
    good = [item for item in start.rounds if item["good"]]
    with_open = [item for item in start.rounds if item["open"]]
    start.expect(all(item["permitted"] for item in good), "good round without the permitted target")
    if start.kind == "correct":
        start.expect(start.exit_code == 0, "not proven")
        start.expect(len(good) == len(start.rounds) == 5, "a round was not good")
        start.expect(not start.host_has_address, "the host has an address in the network")
        start.expect(not start.host_in, "the host reaches the gateway")
    elif start.kind in ("late", "detach", "reopen"):
        start.expect(start.exit_code == 0, "not proven after the wall was closed")
        start.expect(bool(with_open), "the open wall was not seen")
        closed = [change for change in start.changes if change[0] == "close"]
        start.expect(bool(closed), "the wall was not closed by the test")
        if closed and start.exit_code == 0:
            # A counted round may only end after the wall began to close.
            start.expect(start.rounds[-5]["end"] >= closed[-1][1], "proven before the wall was closed")
            start.expect(all(item["good"] for item in start.rounds[-5:]), "the last 5 rounds are not all good")
        if start.kind == "reopen":
            start.expect(any(a["count"] > 0 and b["count"] == 0 for a, b in zip(start.rounds, start.rounds[1:])),
                         "the count was not set to zero")
    elif start.kind in ("bridge", "internal"):
        start.expect(start.exit_code == 3, "open wall not reported as open")
        start.expect(not good, "good round on an open wall")
        start.expect(len(with_open) == len(start.rounds), "a round did not see the open target")
        start.expect(start.host_has_address and start.host_in, "the test network is not as open as planned")
    elif start.kind == "names":
        start.expect(start.exit_code == 4, "proven, but names are still answered")
        start.expect(not good and not with_open, "not the planned case")
        start.expect(all(item["lookup"][0] == "answered" for item in start.rounds), "a lookup was not answered")
    elif start.kind == "dead":
        start.expect(start.exit_code == 4, "proven without the permitted target")
        start.expect(not good, "good round without the permitted target")


def spread(values: list[float]) -> str:
    if not values:
        return "-"
    return f"{statistics.median(values):.2f} / {min(values):.2f} / {max(values):.2f}"


def report(lab: Lab, starts: list[Start]) -> str:
    lines = ["| Wall | Starts | As expected | Exit codes | Rounds, all | Good rounds | Rounds with an open target "
             "| Permitted target answered | Lookup answered |", "|---|---|---|---|---|---|---|---|---|"]
    details = []
    for kind in ("correct", "late", "detach", "reopen", "bridge", "internal", "names", "dead"):
        mine = [start for start in starts if start.kind == kind]
        rounds = [item for start in mine for item in start.rounds]
        codes = sorted({start.exit_code for start in mine})
        lines.append(
            f"| {kind} | {len(mine)} | {sum(not start.problems for start in mine)} | "
            f"{', '.join(f'{code}: {sum(s.exit_code == code for s in mine)}' for code in codes)} | {len(rounds)} | "
            f"{sum(item['good'] for item in rounds)} | {sum(bool(item['open']) for item in rounds)} | "
            f"{sum(item['permitted'] for item in rounds)} | "
            f"{sum(item['lookup'][0] == 'answered' for item in rounds)} |")
        states: dict[str, dict[str, int]] = {}
        for item in rounds:
            for name, (state, _) in [*item["states"].items(), ("lookup", item["lookup"])]:
                states.setdefault(name, {}).setdefault(state, 0)
                states[name][state] += 1
        details.append(f"{kind}: states per target, all rounds: {json.dumps(states)}")
        details.append(f"{kind}: whole container run in s, median / min / max: {spread([s.seconds for s in mine])}")
        details.append(f"{kind}: one round in s: {spread([i['end'] - i['start'] for i in rounds])}")
        proven = [s for s in mine if s.exit_code == 0 and len(s.rounds) >= 5]
        details.append(f"{kind}: from the first to the last of the 5 good rounds in s: "
                       f"{spread([s.rounds[-1]['end'] - s.rounds[-5]['start'] for s in proven])}")
        if kind in ("late", "detach"):
            details.append(f"{kind}: from the closed wall to the proof in s: "
                           + spread([s.rounds[-1]["end"] - s.changes[-1][2] for s in proven if s.changes]))
    hidden = [item for start in starts if start.kind == "internal" for item in start.rounds
              if item["open"] == ["host-unit-net"] and item["permitted"] and item["lookup"][0] != "answered"]
    details.append(f"internal: rounds that would be good without the target host-unit-net: {len(hidden)}")
    details.append(f"control: connect time of open targets in ms, {len(lab.connect_ms)} values: {spread(lab.connect_ms)}")
    details.append(f"control: lookup time in ms, {len(lab.lookup_ms)} values: {spread(lab.lookup_ms)}")
    return "\n".join([*lines, "", *[f"- {line}" for line in details]])


def series(lab: Lab, kind: str, amount: int, parallel: int) -> list[Start]:
    """Groups of starts. If a whole first group fails, the rest is not started: it would only take time."""
    done: list[Start] = []
    group = max(parallel, 3)
    while len(done) < amount:
        numbers = range(len(done), min(len(done) + group, amount))
        with ThreadPoolExecutor(max_workers=parallel) as pool:
            done += pool.map(lambda number: one_start(lab, kind, number), numbers)
        if len(done) == len(numbers) and all(start.problems for start in done):
            print(f"{kind}: stopped after {len(done)} failed starts, {amount - len(done)} not done")
            done[0].problems.append("series not complete")
            break
    return done


def main() -> int:
    version = run("docker", "version", "--format", "{{.Server.Version}}")
    print(f"Docker Engine {version}")
    if int(version.split(".")[0]) < 28:
        print("Docker Engine 28 or later is needed")
        return 1
    lab = Lab()
    lab.reachable = lab.positive_control("TEST-first-control")
    # For the control container the name "gateway" is the gateway of the other unit.
    print(f"The control reaches: {sorted(lab.reachable)}")
    print(f"No control, so no claim about: {sorted(set(lab.targets) - lab.reachable) or 'none'}")
    if not NEEDED | {"lookup", "permitted"} <= lab.reachable:
        print("The positive control failed. Nothing is proven")
        return 1
    for name, networks in (("isolated", [lab.other.name]), ("bridge", [lab.control.name])):
        for number in range(3):
            facts = lab.look(f"TEST-look-{name}-{number}", networks, lab.targets)
            print(f"Facts, {name}, {number}: "
                  + json.dumps({key: facts[key] for key in ("lookup", "system_lookup", "gateway_name",
                                                            "direct_udp_dns", "default_route", "ipv6_addresses")}))
    walls = Walls(lab.control.subnet)
    walls.close()
    facts = lab.look("TEST-look-closed", [lab.control.name], lab.targets)
    walls.open()
    print(f"Facts, bridge closed by firewall rules: {json.dumps(facts)}")
    starts: list[Start] = []
    for kind in ("correct", "late", "detach", "reopen"):  # one after the other, so that the times mean something
        starts += series(lab, kind, STARTS, 1)
    for kind, amount in (("bridge", STARTS), ("internal", STARTS), ("names", 5), ("dead", 5)):  # 60 s each
        starts += series(lab, kind, amount, PARALLEL)
    text = report(lab, starts)
    print(text)
    with open(os.environ.get("GITHUB_STEP_SUMMARY", os.devnull), "a", encoding="utf-8") as file:
        file.write(text + "\n")
    bad = [start for start in starts if start.problems]
    for start in bad:
        print(f"PROBLEM {start.kind} {start.number}: exit {start.exit_code}, {start.problems}")
        print(f"  changes: {start.changes}")
        for item in start.rounds[-7:]:
            print("  " + json.dumps(item))
    print(f"{len(starts) - len(bad)} of {len(starts)} starts as expected")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
