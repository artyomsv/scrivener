"""Plants controls, runs the tools with a marker page, and searches the host. Only for a throwaway machine, as root.

prepare                                        own disk for Docker, own swap file, memory folder
all <search> <python for pages> <make_pages>   controls, runs and searches. Exit 1 if a control was not found, or if
                                               page content was found outside of the memory folders
"""
import base64
import gzip
import json
import os
import re
import secrets
import shutil
import subprocess
import sys
import tarfile
import time
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
RAM = Path("/spike-ram")  # ramfs: this kind of memory folder never goes to swap
DOCKER, DISK, SWAP = Path("/spike-docker"), Path("/spike-docker.img"), Path("/spike-swap")
CORES = Path("/spike-cores")
IMAGE = "spike2-ocr"
MIB = 1024 * 1024
WALLS = [
  "--user", "10001:10001", "--read-only", "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
  "--restart", "no", "--ipc", "private", "--network", "none"]
# The same values as in spike/ocr-image/run-locked.sh. check_settings.py reads them back from the real container.
SETTINGS = [
  *WALLS, "--memory", "4g", "--memory-swap", "4g", "--cpus", "4", "--pids-limit", "512",
  "--tmpfs", "/work:rw,nosuid,nodev,noexec,size=1536m,mode=0700,uid=10001,gid=10001",
  "--tmpfs", "/tmp:rw,nosuid,nodev,noexec,size=256m,mode=0700,uid=10001,gid=10001",
  "--log-driver", "none",
  "--mount", "type=volume,source=spike2-signatures,target=/signatures,readonly"]
UNPACK = ('import os,sys,tarfile\n'
          'tarfile.open(fileobj=sys.stdin.buffer, mode="r|").extractall("/work/in", filter="data")\n'
          'os.execvp("python", ["python", "/work/in/tools.py", sys.argv[1]])')

needles: dict[str, bytes] = {}
fonts: list[bytes] = []  # the pages hold parts of these files, and they are also in the image
places_of: dict[str, set[str]] = {}  # name of a control -> the kinds of place where it must be found
problems: list[str] = []
start_time = 0


def sh(*command: object, **more) -> str:
  return subprocess.run([str(c) for c in command], check=True, stdout=subprocess.PIPE, text=True, **more).stdout


def hide(text: str) -> str:
  """The log of the runner is also a file on this host, so no marker may be printed."""
  return re.sub(r"CANARY[^\s\"]*", "<marker>", text)


def problem(text: str) -> None:
  problems.append(text)
  print("PROBLEM", hide(text))


def prepare() -> None:
  sh("systemctl", "stop", "docker.socket", "docker.service")
  sh("truncate", "--size", "40G", DISK)
  sh("mkfs.ext4", "-q", "-E", "nodiscard", DISK)
  DOCKER.mkdir()
  sh("mount", "-o", "loop,nodiscard", DISK, DOCKER)
  settings = Path("/etc/docker/daemon.json")
  values = json.loads(settings.read_text()) if settings.exists() else {}
  values |= {"data-root": str(DOCKER), "storage-driver": "overlay2"}
  settings.write_text(json.dumps(values))
  sh("systemctl", "start", "docker.service")
  sh("swapoff", "--all")
  # Written with zeros and not only reserved. A reserved file reads as zeros, also after the kernel used it for swap.
  sh("dd", "if=/dev/zero", f"of={SWAP}", "bs=1M", "count=3072", "status=none")
  SWAP.chmod(0o600)
  sh("mkswap", SWAP)
  sh("swapon", SWAP)
  zswap = Path("/sys/module/zswap/parameters/enabled")
  if zswap.exists():
    zswap.write_text("N")
  RAM.mkdir()
  sh("mount", "-t", "ramfs", "-o", "mode=0700", "ramfs", RAM)
  print(sh("docker", "info", "--format", "{{.ServerVersion}} {{.Driver}} {{.DockerRootDir}}"), sh("swapon", "--show"))


# --- needles

def forms(text: str) -> dict[str, bytes]:
  plain = text.encode()
  made = {
    "utf-8": plain, "utf-16-le": text.encode("utf-16-le"), "utf-16-be": text.encode("utf-16-be"),
    "lower": text.lower().encode(), "upper": text.upper().encode(),
    "hex": plain.hex().encode(), "hex-upper": plain.hex().upper().encode()}
  for shift in range(3):
    # Only the characters that do not depend on the bytes before and after the text.
    code = base64.b64encode(b"\0" * shift + plain)
    made[f"base64-{shift}"] = code[-(-shift * 8 // 6):(shift + len(plain)) * 8 // 6]
  unique: dict[bytes, str] = {}
  for name, data in made.items():
    unique.setdefault(data, name)
  return {name: data for data, name in unique.items()}


def new_marker(area: str) -> str:
  return f"CANARY-{area}-" + "".join(secrets.choice("ACDEFHKMNPRTXY34679") for _ in range(16))


def add_text(name: str, text: str) -> None:
  for form, data in forms(text).items():
    needles[f"{name}/{form}"] = data


def control(area: str, *places: str) -> bytes:
  text = new_marker(area)
  add_text(f"CONTROL-{area}", text)
  places_of[f"CONTROL-{area}"] = set(places)
  return text.encode() + b"\n"


# --- controls

def helper(name: str, data: bytes, *more: str, command: str = "cat >/opt/control") -> None:
  subprocess.run(["docker", "run", "-i", "--name", name, "--network", "none", "--user", "0:0", *more, IMAGE,
                  "sh", "-c", command], input=data, check=True, stdout=subprocess.DEVNULL)


def cgroup(container: str) -> Path:
  pid = sh("docker", "inspect", "--format", "{{.State.Pid}}", container).strip()
  return Path("/sys/fs/cgroup" + Path(f"/proc/{pid}/cgroup").read_text().strip().split("::")[1])


def push_out(container: str, amount: str) -> str:
  """Ask the kernel to take memory from this container. It uses swap if it may."""
  group = cgroup(container)
  try:
    (group / "memory.reclaim").write_text(amount)
    answer = "done"
  except OSError as error:
    answer = os.strerror(error.errno)
  return (f"reclaim {amount}: {answer}; memory.swap.current {(group / 'memory.swap.current').read_text().strip()}, "
          f"memory.swap.max {(group / 'memory.swap.max').read_text().strip()}")


def plant() -> None:
  helper("control-layer", control("LAYER", "docker files", "docker disk"))
  sh("docker", "commit", "control-layer", "control-image")
  sh("docker", "rm", "control-layer")
  helper("control-writable", control("WRITABLE", "docker files", "docker disk"))
  # 8 MiB, because a later file can take some of the free blocks.
  helper("control-deleted", control("DELETED", "docker disk") * (8 * MIB // 33))
  sh("sync")
  sh("docker", "rm", "control-deleted")
  helper("control-volume", control("VOLUME", "docker files", "docker disk"),
         "--mount", "type=volume,source=control-volume,target=/data", command="cat >/data/control")
  helper("control-log", control("LOG", "docker files", "docker disk", "docker answers"),
         "--log-driver", "json-file", command="cat")
  text = control("ENVIRONMENT", "docker files", "docker disk", "docker answers").decode().strip()
  sh("docker", "create", "--name", "control-environment", "--env", f"TEST_CONTROL={text}", IMAGE)
  subprocess.run(["logger", "--tag", "TEST"], input=control("JOURNAL", "journal"), check=True)
  Path("/tmp/spike-control-file").write_bytes(control("FILE", "host files"))
  Path("/run/spike-control-run").write_bytes(control("RUN", "host files"))
  # One file for each form. The name of the control has the form in it.
  text = new_marker("FORMS")
  for form, data in forms(text).items():
    needles[f"CONTROL-FORM-{form}/x"] = data
    places_of[f"CONTROL-FORM-{form}"] = {"host files"}
    if form.startswith("base64"):
      data = base64.b64encode(b"x" * int(form[-1]) + text.encode() + b"yz")
    Path(f"/tmp/spike-control-form-{form}").write_bytes(b"before " + data + b" after")
  for area, command in (("GZIP", ["gzip", "-c"]), ("ZSTD", ["zstd", "-cq"])):
    text = control(area, "host files").strip()
    packed = subprocess.run(command, input=secrets.token_hex(4000).encode() + text + secrets.token_hex(4000).encode(),
                            stdout=subprocess.PIPE, check=True).stdout
    if text in packed:
      raise SystemExit(f"{area}: the marker is readable in the packed file, so this control proves nothing")
    Path(f"/tmp/spike-control-{area}").write_bytes(packed)
  data = secrets.token_bytes(48)
  needles["CONTROL-BYTES/x"], places_of["CONTROL-BYTES"] = data, {"host files"}
  Path("/tmp/spike-control-bytes").write_bytes(bytes(5000) + data + bytes(5000))
  # The setting "memory = memory + swap" itself: the same kind of memory folder with and without it.
  for name, area, swap, size, places in (("control-swap", "SWAP", "512m", 200, ["swap"]),
                                         ("control-no-swap", "NOSWAP", "64m", 40, [])):
    data = control(area, *places)
    process = subprocess.Popen(
      ["docker", "run", "-i", "--name", name, *WALLS, "--memory", "64m", "--memory-swap", swap, "--log-driver", "none",
       "--tmpfs", "/work:rw,nosuid,nodev,noexec,size=300m,mode=0700,uid=10001,gid=10001", IMAGE,
       "sh", "-c", "cat >/work/control; echo ready; exec sleep 86400"], stdin=subprocess.PIPE, stdout=subprocess.PIPE)
    process.stdin.write(data * (size * MIB // len(data)))
    process.stdin.close()
    if process.stdout.readline() != b"ready\n":
      problem(f"{name} did not start")
    print(f"{name}: --memory 64m --memory-swap {swap}, {size} MiB in /work;", push_out(name, "30M"))


# --- search

def files_since(root: str) -> list[str]:
  """Files whose content or place changed after the first marker was made. Older ones cannot hold it."""
  found = subprocess.run(["find", root, "-xdev", "-type", "f", "-newerct", f"@{start_time}", "-print0"],
                         stdout=subprocess.PIPE, stderr=subprocess.DEVNULL).stdout
  return [os.fsdecode(x) for x in found.split(b"\0") if x and os.fsdecode(x) not in (str(DISK), str(SWAP))]


def host_mounts() -> list[str]:
  mounts = [line.split() for line in Path("/proc/mounts").read_text().splitlines()]
  return sorted({m[1] for m in mounts if m[2] in ("ext4", "xfs", "btrfs", "vfat", "tmpfs") and m[1] != str(DOCKER)})


def unpacked(paths: list[str]) -> list[str]:
  folder = RAM / "unpacked"
  shutil.rmtree(folder, ignore_errors=True)
  folder.mkdir()
  made = []
  for path in paths:
    try:
      # Without a buffer, so that zstd gets the file from its first byte.
      with open(path, "rb", buffering=0) as stream:
        first = stream.read(4)
        stream.seek(0)
        if first[:2] == b"\x1f\x8b":
          data = gzip.GzipFile(fileobj=stream).read(200 * MIB)
        elif first == b"\x28\xb5\x2f\xfd":
          data = subprocess.run(["zstd", "-dcq"], stdin=stream, stdout=subprocess.PIPE).stdout
        else:
          continue
    except (OSError, EOFError):
      continue
    made.append(str(folder / f"{len(made)}-{Path(path).name}"))
    Path(made[-1]).write_bytes(data)
  return made


def docker_answers() -> list[str]:
  folder = RAM / "answers"
  shutil.rmtree(folder, ignore_errors=True)
  folder.mkdir()

  def keep(name: str, *command: str) -> None:
    with (folder / name).open("wb") as stream:
      subprocess.run(command, stdout=stream, stderr=subprocess.STDOUT)

  keep("info", "docker", "info")
  keep("events", "docker", "events", "--since", str(start_time), "--until", str(int(time.time())), "--format", "{{json .}}")
  for kind, command in (("container", ["ps", "-aq"]), ("image", ["images", "-q"]),
                        ("volume", ["volume", "ls", "-q"]), ("network", ["network", "ls", "-q"])):
    for item in sorted(set(sh("docker", *command).split())):
      keep(f"{kind}-{item}", "docker", kind, "inspect", item)
      if kind == "container":
        keep(f"log-{item}", "docker", "logs", item)
        keep(f"diff-{item}", "docker", "diff", item)
  return [str(x) for x in folder.iterdir()]


def journal() -> list[str]:
  for name, command in (("journal", ["journalctl", "--since", f"@{start_time}", "--output", "export"]), ("dmesg", ["dmesg"])):
    with (RAM / name).open("wb") as stream:
      subprocess.run(command, stdout=stream, check=True)
  return [str(RAM / "journal"), str(RAM / "dmesg")]


def look(program: str, paths: list[str]) -> tuple[dict[str, str], str]:
  (RAM / "needles").write_text("".join(f"{re.sub(r'[^!-~]', '_', name)[:250]} {data.hex()}\n" for name, data in needles.items()))
  answer = subprocess.run([program, str(RAM / "needles")], input=b"".join(os.fsencode(p) + b"\0" for p in paths),
                          stdout=subprocess.PIPE, check=True).stdout.decode(errors="replace").splitlines()
  found = {line.split(" ", 1)[0]: line.split(" ", 1)[1] for line in answer if not line.startswith("#")}
  return found, answer[-1]


def search(program: str, title: str, expected: str = "") -> None:
  """expected: the kind of place where this run must leave page content, as a control for the run before it."""
  print(f"\n== search: {title} ({len(needles)} byte strings)")
  sh("sync")
  Path("/proc/sys/vm/drop_caches").write_text("3")
  time.sleep(2)
  docker_files = [os.fsdecode(x) for x in subprocess.run(
    ["find", str(DOCKER), "-xdev", "-type", "f", "-print0"], stdout=subprocess.PIPE, check=True).stdout.split(b"\0") if x]
  host_files = [path for mount in host_mounts() for path in files_since(mount)]
  kinds = {
    "docker files": docker_files + unpacked(files_since(str(DOCKER))),
    "docker disk": [str(DISK)],
    "docker answers": docker_answers(),
    "journal": journal(),
    "swap": [str(SWAP)],
  }
  results = {kind: look(program, paths) for kind, paths in kinds.items()}
  results["host files"] = look(program, host_files + unpacked(host_files))
  for kind, (found, numbers) in results.items():
    _, files, size, unread = numbers.split()
    wanted = [name for name, places in places_of.items() if kind in places]
    missing = [name for name in wanted if not any(hit.startswith(name + "/") for hit in found)]
    leaks = {name: where for name, where in found.items() if not name.startswith("CONTROL-")}
    print(f"{kind:15} {files:>7} files {int(size) / MIB:9.0f} MiB, not read {unread}; controls found "
          f"{len(wanted) - len(missing)} of {len(wanted)}; page content found: {len(leaks)}")
    if missing or not wanted:
      problem(f"{title}: {kind}: the search did not find {missing}")
    if any(name.startswith("CONTROL-NOSWAP/") for name in found):
      problem(f"{title}: {kind}: the container without swap left its marker")
    if kind == expected:
      print("  found here:", dict(Counter(name.split("/")[0] for name in leaks)), "in",
            sorted({Path(where.split(" ", 2)[2]).name.split(".")[0] for where in leaks.values()}))
      for name, where in list(leaks.items())[:3]:
        print("  ", hide(f"{name}: number, offset, first path: {where}"))
      if not leaks:
        problem(f"{title}: {kind}: control: no page content")
      continue
    for name, where in list(leaks.items())[:40]:
      problem(f"{title}: {kind}: found {name}: number, offset, first path: {where}")


# --- runs

def make_pages(python: str, program: str) -> bytes:
  fonts.extend(x.read_bytes() for x in Path(python).parents[1].glob("lib/python3.*/site-packages/matplotlib/**/*.ttf"))
  if not fonts:
    raise SystemExit("the fonts of the pages were not found")
  marker = new_marker("SPIKE2")
  add_text("PAGE", marker)
  pages = RAM / "pages"
  sh(python, "-B", program, "--out", pages, "--sets", "3", "--marker", marker)
  if any(marker not in (pages / f"truth/p00{n}.txt").read_text() for n in (1, 2, 3)):
    raise SystemExit("the marker is not on each page")
  if marker.encode() not in (pages / "sets/s3-text.pdf").read_bytes():
    print("the marker is not in one piece in the text PDF")
  for number in (1, 2, 3):
    data = (pages / f"scans/p00{number}.jpg").read_bytes()
    for part in range(1, 20):
      piece = data[len(data) * part // 20:][:48]
      if len(set(piece)) >= 20:
        needles[f"PICTURE/p00{number}-{part}"] = piece
  names = {"scan.pdf": pages / "sets/s3-scan.pdf", "text.pdf": pages / "sets/s3-text.pdf",
           "page.jpg": pages / "scans/p001.jpg", "tools.py": HERE / "tools.py"}
  with tarfile.open(RAM / "input.tar", "w") as archive:
    for name, path in names.items():
      archive.add(path, name)
  return marker


class Run:
  def __init__(self, mode: str, trace: bool = False, core: str = "0:0") -> None:
    self.mode, self.name = mode, f"sandbox-{mode}-{core[0]}"
    self.output, self.trace = RAM / f"output-{mode}", RAM / f"trace-{mode}"
    sh("docker", "create", "-i", "--name", self.name, *SETTINGS, "--ulimit", f"core={core}", IMAGE, "python", "-c",
       UNPACK, mode)
    settings = subprocess.run(["python3", "-B", HERE.parent / "ocr-image/check_settings.py", self.name],
                              stdout=subprocess.PIPE, text=True).stdout.splitlines()[-1]
    print(f"\n== run: {mode}, core={core}; different from part 04, section 15.2: {settings}")
    if settings != ("wrong: none" if core == "0:0" else "wrong: ['core dump']"):
      problem(f"{mode}: settings {settings}")
    self.start = time.time()
    self.client = subprocess.Popen(["docker", "start", "--attach", "--interactive", self.name], stdin=subprocess.PIPE,
                                   stdout=self.output.open("wb"), stderr=subprocess.STDOUT)
    while self.state("Pid") == "0":
      time.sleep(0.1)
    self.tracer = None
    if trace:
      # Python waits for its input now, so strace sees everything after this point.
      self.trace.mkdir()
      calls = "open,openat,openat2,creat,mkdir,mkdirat,mknod,mknodat,rename,renameat,renameat2,link,linkat," \
              "symlink,symlinkat,truncate,memfd_create,mq_open"
      self.tracer = subprocess.Popen(
        ["strace", "-ff", "-ttt", "-y", "-s", "300", "-e", f"trace={calls}", "-o", str(self.trace / "t"),
         "-p", self.state("Pid")], stderr=(RAM / "strace-messages").open("wb"))
      time.sleep(3)
    self.client.stdin.write((RAM / "input.tar").read_bytes())
    self.client.stdin.close()

  def state(self, field: str) -> str:
    return sh("docker", "inspect", "--format", f"{{{{.State.{field}}}}}", self.name).strip()

  def lines(self) -> list[dict]:
    return [json.loads(x[5:]) for x in self.output.read_text(errors="replace").splitlines()
            if x.startswith("LINE ") and x.endswith("}")]

  def wait_for(self, step: str, seconds: int = 1500) -> None:
    for _ in range(seconds):
      if any(x.get("start") == step for x in self.lines()):
        return
      if self.client.poll() is not None:
        break
      time.sleep(1)
    raise SystemExit(f"{self.mode}: step {step} did not start: " + hide(self.output.read_text(errors="replace")[-2000:]))

  def finish(self, marker: str) -> None:
    self.client.wait(timeout=2700)
    print(f"{self.mode}: exit code {self.state('ExitCode')}, killed for memory {self.state('OOMKilled')}, "
          f"{time.time() - self.start:.0f} s; docker diff: {sh('docker', 'diff', self.name).split()}")
    samples = font_parts = 0
    for line in self.lines():
      if "sample" in line:
        data = base64.b64decode(line["sample"])
        if any(data in font for font in fonts):
          font_parts += 1
          continue
        samples += 1
        needles.setdefault(f"SAMPLE/{self.mode}-{samples}{line['path']}", data)
      elif "end" in line:
        words = line.get("marker_words", [])
        for number, word in enumerate(words):
          if len(word) >= 16 and marker not in word:
            add_text(f"READ/{self.mode}-{line['end']}-{number}", word[:100])
        print(f"  {line['end']:20} exit {line['code']:3}; marker read exactly {sum(marker in w for w in words)} times, "
              f"other readings {sum(marker not in w for w in words)}; own messages: {line['message_lines']} lines, "
              f"with marker: {line['messages_hold_marker']}", hide(str(line.get("last_messages", ""))))
        if line["code"] and line["end"] != "crash":
          problem(f"{self.mode}: {line['end']} failed")
      elif "planted" in line and line["planted"] != 30:
        problem(f"the write to the root was not refused: {line}")
      elif "left" in line:
        print("  files in the memory folders at the end:", line["left"])
    print(f"  byte strings taken from temporary files: {samples}, and left out as part of a font: {font_parts}")

  def files_written(self) -> None:
    """Each file that was made or opened for writing, also a file that was deleted at once."""
    self.tracer.wait(timeout=60)
    steps = [(x["start"], x["t"], next((y["t"] for y in self.lines() if y.get("end") == x["start"]), 1e12))
             for x in self.lines() if "start" in x]
    inside, outside, calls = Counter(), Counter(), 0
    for file in self.trace.iterdir():
      for line in file.read_text(errors="replace").splitlines():
        match = re.match(r"([\d.]+) (\w+)\((.*)\)\s+= (-?\d+)(?:<(.*?)>(?:\(deleted\))?)? ?(\w*)", line)
        if not match:
          continue
        calls += 1
        when, call, values, code, real, error = match.groups()
        if call.startswith("open") and not re.search(r"O_(WRONLY|RDWR|CREAT|TRUNC|TMPFILE)", values):
          continue
        names = re.findall(r'"([^"]*)"', values)
        path = real if real and call != "memfd_create" else (names or ["?"])[-1]
        if path and not path.startswith("/") and call not in ("memfd_create", "mq_open"):
          base = re.search(r"AT_FDCWD<([^>]*)>", values)
          path = os.path.join(base.group(1) if base else "?", path)
        step = next((name for name, first, last in steps if first <= float(when) <= last), "between the steps")
        path = re.sub(r"(?<=^/work/tmp/)[a-z0-9_]{8}$|(?<=/sem\.)[A-Za-z0-9]{6}$|(?<=/sem\.mp-)[a-z0-9_]{8}$", "*", path)
        path = re.sub(r"[0-9a-f]{8,}", "*", re.sub(r"(?<=tmp)[a-z0-9_]{8}\b", "*", path))
        path = re.sub(r"\d+", "#", path)
        result = error if int(code) < 0 else "ok"
        in_memory = path.startswith(("/work/", "/tmp/")) and call != "memfd_create"
        (inside if in_memory else outside)[(step, call, path, result)] += 1
    print(f"\n== files that were made or opened for writing ({calls} calls seen by strace)")
    for title, table in (("outside of /work and /tmp", outside), ("in /work and /tmp", inside)):
      print(f"-- {title}: {len(table)} rows")
      for (step, call, path, result), number in sorted(table.items())[:250]:
        print(f"  {step:20} {number:5} x {call:12} {result:7} {hide(path)}")
    everything = list(outside) + list(inside)
    for path, result in (("/opt/venv/TEST-planted-root", "EROFS"), ("/dev/shm/TEST-planted-shm", "ok"),
                         ("/work/tmp/TEST-planted-short", "ok")):
      if not any(x[2] == path and x[3] == result for x in everything):
        problem(f"strace did not show the planted file {path} {result}")


def core_dumps() -> None:
  """Does "core dump size 0" hold back a dump if the host gives dumps to a program ("|" in core_pattern)?

  own: no limit from Docker, and the first process sets the limit 1 itself. A pod has no setting for this limit.
  """
  pattern = Path("/proc/sys/kernel/core_pattern")
  before = pattern.read_text().strip()
  CORES.mkdir()
  print(f"\n== core dumps. core_pattern of this machine: {before}")
  code = "import os,sys; text=sys.stdin.buffer.read(); os.kill(os.getpid(), 11)"
  parent = ("import subprocess,sys; data=sys.stdin.buffer.read(); "
            f"print(subprocess.run([sys.executable,'-c',{code!r}],input=data).returncode)")
  try:
    for kind, value in (("program", f"|/usr/bin/dd of={CORES}/core bs=1M"), ("file", f"{CORES}/core")):
      pattern.write_text(value)
      for limit in ("0:0", "1:1", "-1:-1", "own"):
        text = new_marker("CORE").encode()
        target = CORES / "core"
        target.unlink(missing_ok=True)
        # A file is written in the container itself, so there the pattern needs a folder that exists: /dev/shm.
        if kind == "file":
          pattern.write_text("/dev/shm/core")
        shown = subprocess.run(
          ["docker", "run", "--rm", "-i", *WALLS, "--log-driver", "none", "--ulimit",
           "core=-1:-1" if limit == "own" else f"core={limit}", IMAGE, "python", "-c",
           ("import resource; resource.setrlimit(resource.RLIMIT_CORE, (1, 1)); " if limit == "own" else "") + parent + "; import os; p='/dev/shm/core'; f=[x for x in os.listdir('/dev/shm') if x.startswith('core')]; "
                    "print(sum(os.path.getsize('/dev/shm/'+x) for x in f), any(data in open('/dev/shm/'+x,'rb').read() for x in f))"],
          input=text, stdout=subprocess.PIPE, check=True).stdout.decode().split()
        time.sleep(3)
        if kind == "program":
          data = target.read_bytes() if target.exists() else b""
          answer = f"{len(data)} bytes on the host disk, marker in it: {text in data}"
        else:
          answer = f"{shown[1]} bytes in the container, marker in it: {shown[2]}"
        print(f"  dump goes to a {kind:7} limit {limit:6} exit of the worker {shown[0]}: {answer}")
        if limit == "-1:-1" and "True" not in answer:
          problem(f"control: no dump to a {kind} without a limit")
  finally:
    pattern.write_text(before)


def everything(program: str, python: str, make: str) -> None:
  global start_time
  start_time = int(time.time()) - 1
  images = sh("docker", "images", "--no-trunc", "-q", IMAGE)
  plant()
  marker = make_pages(python, make)
  search(program, "controls planted, before the runs")

  normal = Run("normal", trace=True)
  normal.finish(marker)
  normal.files_written()
  search(program, "after a normal run")
  sh("docker", "rm", "--volumes", normal.name)

  killed = Run("killed")
  killed.wait_for("docling-rapidocr")
  time.sleep(20)
  sh("docker", "pause", killed.name)
  pid = killed.state("Pid")
  live = [os.path.join(b, n) for b, _, names in os.walk(f"/proc/{pid}/root/work") for n in names]
  found, _ = look(program, live)
  print("in /work of the running container the same program finds:",
        Counter(name.split("/")[0] for name in found if not name.startswith("CONTROL-")))
  if not any(name.startswith("PAGE/") for name in found) or not any(name.startswith("PICTURE/") for name in found):
    problem("the marker or the picture was not found in the running container")
  print("running container:", push_out(killed.name, "1G"))
  search(program, "while OCR runs (container is paused)")
  sh("docker", "unpause", killed.name)
  sh("docker", "kill", killed.name)
  killed.finish(marker)
  search(program, "after a killed run")
  sh("docker", "rm", "--volumes", killed.name)

  memory = Run("memory")
  memory.finish(marker)
  if memory.state("OOMKilled") != "true":
    problem("the run at the memory limit was not killed")
  search(program, "after a run that was killed at the memory limit")
  sh("docker", "rm", "--volumes", memory.name)

  # First with the limit that holds. The second run is its control: the same crash with the value of the specification.
  for core, expected in (("1:1", ""), ("0:0", "host files")):
    crash = Run("crash", core=core)
    crash.finish(marker)
    sh("docker", "rm", "--volumes", crash.name)
    time.sleep(5)
    search(program, f"after a crashed worker with core={core}, all sandboxes removed", expected)
  if images != sh("docker", "images", "--no-trunc", "-q", IMAGE):
    problem("the image changed")

  core_dumps()
  sh("docker", "rm", "--force", *sh("docker", "ps", "-aq").split())
  print(f"\n{len(problems)} problems")
  for text in problems:
    print(" ", hide(text)[:400])
  sys.exit(1 if problems else 0)


if __name__ == "__main__":
  if sys.argv[1] == "prepare":
    prepare()
  else:
    everything(*sys.argv[2:])
