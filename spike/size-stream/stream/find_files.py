"""Looks for files that hold the marker, in running containers. Runs as root on the machine of the containers.

A file can be open and have no name: nginx deletes the name of a temporary file directly after it made it.
So a search by name is not enough. This script also reads all open files through /proc.

  scan  <marker> <name>...                   every file of each container, one time
  watch <marker> <stop file> <name>...       open files, /tmp and /dev/shm again and again, until the stop file exists
  memory <stop file> <name>                  highest memory of the container, until the stop file exists

The exit code of scan and watch is 0 if no file has the marker and 3 if one has it.
"""

import os
import stat
import subprocess
import sys
import time

PART = 1 << 18


def group(name):
    ident = subprocess.run(["docker", "inspect", "--format", "{{.Id}}", name],
                           check=True, capture_output=True, text=True).stdout.strip()
    folder = f"/sys/fs/cgroup/system.slice/docker-{ident}.scope"
    if not os.path.isdir(folder):
        raise SystemExit(f"no cgroup folder for {name}")
    return folder


def processes(folder):
    with open(f"{folder}/cgroup.procs") as lines:
        return [line.strip() for line in lines]


def holds(path, marker, whole):
    """The body repeats the marker every 4,096 bytes, so 256 KiB from the start are enough while we watch."""
    with open(path, "rb", buffering=0) as file:
        rest = b""
        while True:
            part = file.read(PART)
            if not part:
                return False
            if marker in rest + part:
                return True
            if not whole:
                return False
            rest = part[-len(marker):]


def named(root, folders):
    for start in folders:
        for folder, inner, files in os.walk(root + start):
            if start == "/" and folder == root + "/":
                inner[:] = [one for one in inner if one not in ("proc", "sys", "dev")]
            for file in files:
                path = os.path.join(folder, file)
                try:
                    if stat.S_ISREG(os.lstat(path).st_mode):
                        yield path
                except OSError:
                    pass


def opened(pid):
    folder = f"/proc/{pid}/fd"
    try:
        numbers = os.listdir(folder)
    except OSError:
        return
    for number in numbers:
        path = f"{folder}/{number}"
        try:
            info = os.stat(path)
            if not stat.S_ISREG(info.st_mode):
                continue
            with open(f"/proc/{pid}/fdinfo/{number}") as lines:
                flags = next(int(line.split()[1], 8) for line in lines if line.startswith("flags"))
            if flags & os.O_ACCMODE or info.st_nlink == 0:
                yield path, os.readlink(path), info.st_size
        except (OSError, StopIteration):
            pass


def scan(marker, names):
    found = 0
    for name in names:
        pids = processes(group(name))
        count = 0
        paths = {path: path for path in named(f"/proc/{pids[0]}/root", ["/", "/dev/shm"])}
        for pid in pids:
            paths.update({path: target for path, target, _ in opened(pid)})
        for path, target in paths.items():
            try:
                hit = holds(path, marker, True)
            except OSError:
                continue
            count += 1
            if hit:
                found += 1
                print(f"FOUND scan {name}: {target}")
        print(f"RESULT scan {name}: files_read={count}")
        if count < 10:
            raise SystemExit("too few files, the search does not work")
    return found


def watch(marker, stop, names):
    groups = {name: group(name) for name in names}
    hits, writable, sizes = set(), set(), {}
    rounds, slowest = 0, 0.0
    while True:
        last = os.path.exists(stop)
        begin = time.monotonic()
        for name, folder in groups.items():
            pids = processes(folder)
            seen = [(path, target, size) for pid in pids for path, target, size in opened(pid)]
            for path in named(f"/proc/{pids[0]}/root", ["/tmp", "/dev/shm"]):
                seen.append((path, path.split("/root", 1)[1], 0))
            for path, target, size in seen:
                key = (name, target)
                writable.add(key)
                sizes[key] = max(size, sizes.get(key, 0))
                try:
                    if key not in hits and holds(path, marker, False):
                        hits.add(key)
                except OSError:
                    pass
        rounds += 1
        slowest = max(slowest, time.monotonic() - begin)
        if last:
            break
        time.sleep(0.005)
    for name, target in sorted(writable):
        word = "FOUND" if (name, target) in hits else "seen, no marker"
        print(f"{word} watch {name}: {target} size={sizes[(name, target)]}")
    print(f"RESULT watch rounds={rounds} slowest_round_ms={slowest * 1000:.0f} files_with_marker={len(hits)}")
    return len(hits)


def memory(stop, name):
    folder = group(name)
    values = []
    while not os.path.exists(stop):
        with open(f"{folder}/memory.stat") as lines:
            values.append(next(int(line.split()[1]) for line in lines if line.startswith("anon ")))
        time.sleep(0.01)
    print(f"anon_first_mib={values[0] / 2**20:.1f} anon_highest_mib={max(values) / 2**20:.1f} "
          f"anon_last_mib={values[-1] / 2**20:.1f} samples={len(values)}")


def main():
    command, *rest = sys.argv[1:]
    if command == "memory":
        memory(rest[0], rest[1])
    elif command == "scan":
        sys.exit(3 if scan(rest[0].encode(), rest[1:]) else 0)
    elif command == "watch":
        sys.exit(3 if watch(rest[0].encode(), rest[1], rest[2:]) else 0)
    else:
        raise SystemExit(__doc__)


main()
