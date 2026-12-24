"""Virus scan with the official signatures inside the locked container (E02-09, S2-6).

checks           exit codes and messages of the command of part 04, section 20.4, and of its repairs
measure          one warm-up and 5 runs per file: time and memory
alone <engine>   layout and OCR of 5 pages, no scan
after <engine>   one scan, then the same OCR
with <engine>    scans all the time while the same OCR runs
"""
import json
import os
import statistics
import struct
import subprocess
import sys
import threading
import time
import zipfile
import zlib
from pathlib import Path

MIB = 1024 * 1024
IN, OUT, CLAM = Path("/work/in"), Path("/work/out"), Path("/work/clam")
LINK = "/signatures/current"
FIXED = LINK + "/"
AGE = "--fail-if-cvd-older-than=7"
LIMITS = ["--max-filesize=100M", "--max-scansize=400M", "--max-recursion=17", "--alert-exceeds-max=yes"]
MARKER = OUT / "marker"
FIFTY = 50 * 1000 * 1000


def eicar() -> bytes:
  """The harmless test text of eicar.org. In parts, so that no scanner stops this repository."""
  return "".join(("X5O!P%@AP[4", "\\PZX54(P^)", "7CC)7}$", "EICAR", "-STANDARD-", "ANTIVIRUS", "-TEST-",
                  "FILE!$H+H*")).encode("ascii")


def say(**values: object) -> None:
  print("RESULT " + json.dumps(values, ensure_ascii=False), flush=True)


def scan(files: list[Path], database: str = FIXED, more: tuple[str, ...] = (AGE,), infected: bool = True,
         scan_ms: int = 300000) -> dict:
  """The command of part 04, section 20.4. Without --infected there is also a line for a clean file."""
  command = ["clamscan", f"--database={database}", f"--tempdir={CLAM}", "--no-summary",
             *(["--infected"] if infected else []), *LIMITS, f"--max-scantime={scan_ms}",
             *more, *map(str, files)]
  start = time.monotonic()
  child = subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
  output = child.stdout.read()
  _, status, usage = os.wait4(child.pid, 0)
  child.returncode = os.waitstatus_to_exitcode(status)
  return {"exit": child.returncode, "seconds": round(time.monotonic() - start, 2),
          "cpu_seconds": round(usage.ru_utime + usage.ru_stime, 2), "max_rss_mib": round(usage.ru_maxrss / 1024),
          "output": output.strip()[-1200:]}


def verdict(result: dict, file: Path) -> str:
  """Proposal for the product. The marker is scanned in the same run; if it is not found, nothing counts."""
  lines = result["output"].splitlines()
  if not any(x.startswith(f"{MARKER}: ") and x.endswith(" FOUND") for x in lines):
    return "scan did not work"
  own = [x[len(f"{file}: "):] for x in lines if x.startswith(f"{file}: ")]
  if own == ["OK"]:
    return "clean"
  if own and all(x.endswith(" FOUND") for x in own):
    return "limit" if all(x.startswith("Heuristics.Limits") for x in own) else "virus"
  return "scan did not work"


def picture_size(jpeg: bytes) -> tuple[int, int]:
  place = 2
  while jpeg[place + 1] not in (0xC0, 0xC1, 0xC2):
    place += 2 + struct.unpack(">H", jpeg[place + 2:place + 4])[0]
  height, width = struct.unpack(">HH", jpeg[place + 5:place + 9])
  return width, height


def make_pdf(path: Path, size: int, attached: bytes | None = None) -> int:
  """The scanned TEST- pages again and again until the size is reached. A last attached file is possible."""
  pictures = [(IN / f"scans/p00{n}.jpg").read_bytes() for n in range(1, 6)]
  places, kids = {}, []
  with path.open("wb") as stream:
    def put(number: int, head: str, body: bytes | None = None) -> None:
      places[number] = stream.tell()
      stream.write(f"{number} 0 obj\n<< {head}".encode())
      if body is not None:
        stream.write(f" /Length {len(body)} >>\nstream\n".encode() + body + b"\nendstream\nendobj\n")
      else:
        stream.write(b" >>\nendobj\n")

    stream.write(b"%PDF-1.7\n")
    number = 5
    while stream.tell() < size:
      picture = pictures[len(kids) % 5]
      width, height = picture_size(picture)
      # clamscan does not look twice at the same content. So each picture gets another end.
      put(number, f"/Type /XObject /Subtype /Image /Width {width} /Height {height} /ColorSpace /DeviceGray "
          "/BitsPerComponent 8 /Filter /DCTDecode", picture + f"TEST-{number:08d}".encode())
      put(number + 1, "", b"q 595 0 0 842 0 0 cm /I Do Q")
      put(number + 2, f"/Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents {number + 1} 0 R "
          f"/Resources << /XObject << /I {number} 0 R >> >>")
      kids.append(f"{number + 2} 0 R")
      number += 3
    names = ""
    if attached is not None:
      put(3, "/Type /Filespec /F (TEST-attached) /EF << /F 4 0 R >>")
      put(4, "/Type /EmbeddedFile /Filter /FlateDecode", zlib.compress(attached))
      names = " /Names << /EmbeddedFiles << /Names [(TEST-attached) 3 0 R] >> >>"
    put(1, f"/Type /Catalog /Pages 2 0 R{names}")
    put(2, f"/Type /Pages /Count {len(kids)} /Kids [{' '.join(kids)}]")
    start = stream.tell()
    stream.write(f"xref\n0 {number}\n0000000000 65535 f \n".encode())
    for n in range(1, number):
      stream.write(f"{places[n]:010d} 00000 n \n".encode() if n in places else b"0000000000 00000 f \n")
    stream.write(f"trailer\n<< /Size {number} /Root 1 0 R >>\nstartxref\n{start}\n%%EOF\n".encode())
  return len(kids)


def make_files() -> dict[str, Path]:
  files = {name: OUT / name for name in (
    "eicar", "clean", "fifty.pdf", "fifty-virus.pdf", "zip-virus", "zip-large", "zip-deep", "over-limit", "missing")}
  MARKER.write_bytes(eicar())
  files["eicar"].write_bytes(eicar())
  files["clean"].write_bytes((IN / "sets/s5-text.pdf").read_bytes())
  pages = make_pdf(files["fifty.pdf"], FIFTY)
  make_pdf(files["fifty-virus.pdf"], FIFTY, eicar())
  import pypdfium2
  document = pypdfium2.PdfDocument(files["fifty.pdf"])
  assert len(document) == pages and document[pages - 1].render(scale=0.1).to_pil().getextrema() != (255, 255)
  document.close()
  with zipfile.ZipFile(files["zip-virus"], "w", zipfile.ZIP_DEFLATED) as packed:
    packed.writestr("TEST-1", b"TEST" * 1000)
    packed.writestr("TEST-2", eicar())
  # 6 files with 90 MB each: more than the 400 MB of --max-scansize, but none is over --max-filesize.
  with zipfile.ZipFile(files["zip-large"], "w", zipfile.ZIP_DEFLATED) as packed:
    for number in range(6):
      with packed.open(f"TEST-{number}", "w") as stream:
        for _ in range(90):
          stream.write(bytes([65 + number]) * 1_000_000)
  inner = eicar()
  for number in range(20):
    step = OUT / "step"
    with zipfile.ZipFile(step, "w", zipfile.ZIP_DEFLATED) as packed:
      packed.writestr("TEST-inner", inner)
    inner = step.read_bytes()
    step.unlink()
  files["zip-deep"].write_bytes(inner)
  with files["over-limit"].open("wb") as stream:
    stream.truncate(101 * MIB)
  say(step="files", pages_of_50_mb=pages, bytes={k: v.stat().st_size for k, v in files.items() if v.exists()})
  return files


def checks() -> bool:
  files = make_files()
  real = os.path.realpath(LINK)
  wrong = []

  def expect(name: str, result: dict, code: int, message: str) -> None:
    good = result["exit"] == code and message.lower() in result["output"].lower()
    if not good:
      wrong.append(name)
    say(check=name, as_expected=good, **result)

  eicar_file, clean = [files["eicar"]], [files["clean"]]
  expect("specification: link, age check; EICAR", scan(eicar_file, LINK), 0, "")
  expect("link with /, age check; EICAR", scan(eicar_file), 1, "eicar")
  expect("link with /, age check; clean", scan(clean), 0, "")
  expect("link with /, age check; over 100 MB", scan([files["over-limit"]]), 1, "Heuristics.Limits")
  expect("real folder, age check; EICAR", scan(eicar_file, real), 1, "eicar")
  expect("link, no age check; EICAR", scan(eicar_file, LINK, ()), 1, "eicar")
  expect("official main.cvd alone, too old", scan(eicar_file, "/signatures/old"), 2, "older than 7 days")
  expect("the same with a new date in the header", scan(eicar_file, "/signatures/redated"), 2, "")
  expect("one bit is different", scan(eicar_file, "/signatures/damaged"), 2, "")
  expect("one bit is different, MD5 fits", scan(eicar_file, "/signatures/forged"), 2, "")
  expect("empty folder", scan(eicar_file, "/signatures/empty"), 2, "")

  def judge(name: str, result: dict, wanted: dict[str, str]) -> None:
    found = {key: verdict(result, files[key]) for key in wanted}
    if found != wanted:
      wrong.append(name)
    say(check=name, as_expected=found == wanted, verdicts=found, **result)

  batch = {"clean": "clean", "eicar": "virus", "fifty.pdf": "clean", "fifty-virus.pdf": "virus", "zip-virus": "virus",
           "zip-large": "limit", "zip-deep": "limit", "over-limit": "limit"}
  judge("marker in the same run", scan([MARKER, *(files[x] for x in batch)], infected=False), batch)
  judge("marker, clean file", scan([MARKER, *clean], infected=False), {"clean": "clean"})
  judge("marker, missing file", scan([MARKER, files["missing"]], infected=False), {"missing": "scan did not work"})
  judge("marker, link of the specification", scan([MARKER, *clean], LINK, infected=False),
        {"clean": "scan did not work"})
  # The first run of this spike gave the option twice. Then the first value counts, and nothing was limited.
  judge("marker, scan time of 2 s", scan([MARKER, files["fifty.pdf"]], infected=False, scan_ms=2000),
        {"fifty.pdf": "limit"})
  expect("scan time of 2 s, no marker", scan([files["fifty.pdf"]], scan_ms=2000), 1, "Heuristics.Limits")
  left = [str(x) for x in CLAM.rglob("*")]
  say(step="end", other_than_expected=wrong, left_in_tempdir=left)
  return not wrong and not left


def make_heavy(path: Path) -> None:
  """4 files with 90 MB each, just under the 400 MB of --max-scansize. No two blocks are the same."""
  block = os.urandom(20_000)
  with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as packed:
    for number in range(4):
      with packed.open(f"TEST-{number}", "w") as stream:
        for part in range(4500):
          stream.write(f"{number:04d}{part:08d}".encode() + block[12:])


def measure() -> bool:
  files = make_files()
  heavy = OUT / "heavy"
  make_heavy(heavy)
  small, large = files["clean"], files["fifty.pdf"]
  for name in ("fifty-virus.pdf", "zip-virus", "zip-large", "zip-deep", "over-limit", "eicar"):
    files[name].unlink()
  good = True
  for name, given, infected, code, count in (
      ("small file", [small], True, 0, 6), ("50 MB file", [large], True, 0, 6),
      ("50 MB file and marker", [MARKER, large], False, 1, 6), ("360 MB in a zip", [heavy], True, 0, 3)):
    with Watch() as watch:
      runs = [scan(given, infected=infected) for _ in range(count)]
    assert all(x["exit"] == code for x in runs), runs
    seconds = [x["seconds"] for x in runs]
    good &= max(seconds) <= 60
    say(measure=name, warm_up=seconds[0], runs=seconds[1:], median=statistics.median(seconds[1:]), slowest=max(seconds[1:]),
        cpu_seconds=[x["cpu_seconds"] for x in runs], max_rss_mib=max(x["max_rss_mib"] for x in runs), **watch.peak())
  return good


class Watch:
  """Highest memory of the container, read 10 times per second: programs (anon) and memory folders (shmem)."""

  def __enter__(self) -> "Watch":
    self.top, self.done = [0, 0, 0], threading.Event()
    self.thread = threading.Thread(target=self.run)
    self.thread.start()
    return self

  def run(self) -> None:
    while not self.done.wait(0.1):
      stat = dict(x.split() for x in Path("/sys/fs/cgroup/memory.stat").read_text().splitlines())
      now = int(stat["anon"]), int(stat["shmem"])
      self.top = [max(a, b) for a, b in zip(self.top, (*now, sum(now)), strict=True)]

  def __exit__(self, *_: object) -> None:
    self.done.set()
    self.thread.join()

  def peak(self) -> dict:
    return dict(zip(("peak_programs_mib", "peak_folders_mib", "peak_both_mib"), (round(x / MIB) for x in self.top)))


def with_ocr(mode: str, engine: str) -> bool:
  large = OUT / "fifty.pdf"
  make_pdf(large, FIFTY)
  command = [sys.executable, str(IN / "trial.py"), f"ocr_{engine}"]
  scans = []
  with Watch() as watch:
    if mode == "after":
      scans.append(scan([large]))
    start = time.monotonic()
    child = subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
    while mode == "with" and child.poll() is None:
      scans.append(scan([large]))
      scans[-1]["ocr_still_ran"] = child.poll() is None
    output = child.stdout.read()
    child.wait()
    seconds = round(time.monotonic() - start, 1)
  line = next((x for x in output.splitlines() if x.startswith("RESULT ")), "RESULT {}")
  result = json.loads(line[7:])
  # In the mode "with" the last scan can end after the OCR, so the time of the OCR is taken from its own report.
  say(together=mode, engine=engine, ocr={k: v for k, v in result.items() if k != "pages"},
      seconds_until_all_ended=seconds, scans=[{k: v for k, v in x.items() if k != "output"} for x in scans], **watch.peak())
  return bool(result.get("ok")) and all(x["exit"] == 0 for x in scans)


def main() -> int:
  for folder in (os.environ["HOME"], os.environ["TMPDIR"], CLAM, OUT):
    os.makedirs(folder, exist_ok=True)
  mode, engine = sys.argv[1:3]
  good = {"checks": checks, "measure": measure}[mode]() if not engine else with_ocr(mode, engine)
  events = dict(x.split() for x in Path("/sys/fs/cgroup/memory.events").read_text().splitlines())
  say(step="container", peak_with_file_cache_mib=round(int(Path("/sys/fs/cgroup/memory.peak").read_text()) / MIB),
      killed=events["oom_kill"])
  return 0 if good else 1


if __name__ == "__main__":
  sys.exit(main())
