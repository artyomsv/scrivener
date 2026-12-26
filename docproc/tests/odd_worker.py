"""Workers that do what they must not. tests/test_scan.py starts them."""

import json
import os
import subprocess
import sys
import time


def main(kind: str) -> None:
    match kind:
        case "environment":
            print(json.dumps([sorted(os.environ), os.getcwd()]), flush=True)
        case "files":
            print(json.dumps(sorted(os.listdir("/proc/self/fd"))), flush=True)
        case "ready":
            print("ready", flush=True)
            time.sleep(600)
        case "silent":
            time.sleep(600)
        case "endless":
            while True:
                print("x" * 1000)
        case "long":
            print("x" * 90_000)
            print("x" * 9_000_000)
        case "half":
            print("TEST", end="", flush=True)
        case "fault":
            print("TEST", flush=True)
            sys.exit(3)
        case "child":
            child = subprocess.Popen(["sleep", "600"])
            print(child.pid, flush=True)
            time.sleep(600)


if __name__ == "__main__":
    main(sys.argv[1])
