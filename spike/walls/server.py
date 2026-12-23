"""Dummy gateway and stand-ins: a TCP listener that answers each connection with one line.

LISTEN_PORTS   ports, separated by commas
LISTEN_SUBNET  listen only on the own address in this subnet (part 04, section 15.1); empty = all
"""
import ipaddress
import os
import socketserver
import subprocess
import threading


class Answer(socketserver.BaseRequestHandler):
    def handle(self) -> None:
        try:
            self.request.sendall(b"TEST-OK\n")
        except OSError:
            pass


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


def own_address(subnet: str) -> str:
    net = ipaddress.ip_network(subnet)
    text = subprocess.run(["ip", "-o", "-4", "addr"], capture_output=True, text=True, check=True).stdout
    for line in text.splitlines():
        address = line.split()[3].split("/")[0]
        if ipaddress.ip_address(address) in net:
            return address
    raise SystemExit("no own address in the subnet")


def main() -> None:
    subnet = os.environ.get("LISTEN_SUBNET", "")
    address = own_address(subnet) if subnet else "0.0.0.0"
    servers = [Server((address, int(port)), Answer) for port in os.environ["LISTEN_PORTS"].split(",")]
    print("listening", flush=True)
    for server in servers[1:]:
        threading.Thread(target=server.serve_forever, daemon=True).start()
    servers[0].serve_forever()


main()
