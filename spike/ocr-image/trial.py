"""Run each tool of the trial image inside the locked container. One child process per tool.

all <expect locked: yes|no>   run everything, print one JSON line per step, exit 1 if a step failed
"""
import json
import os
import resource
import re
import socket
import subprocess
import sys
import tempfile
import threading
import time
from pathlib import Path

IN = Path("/work/in")
MIB = 1024 * 1024
MARKER = "TEST-VIRUS-MARKER"


def say(**values: object) -> None:
    print("RESULT " + json.dumps(values, ensure_ascii=False), flush=True)


def read(path: str) -> str:
    try:
        return Path(path).read_text().strip()
    except OSError as error:
        return type(error).__name__


def step_walls() -> dict:
    """What the kernel says, not what Docker was asked for."""
    status = dict(line.split(":", 1) for line in read("/proc/self/status").splitlines())
    mounts = [line.split() for line in read("/proc/mounts").splitlines()]
    writable = {m[1]: m[3] for m in mounts if "rw" in m[3].split(",") and os.access(m[1], os.W_OK)}
    facts = {
        "uid_gid": [os.getuid(), os.getgid()],
        "capabilities": [status[k].strip() for k in ("CapEff", "CapPrm", "CapBnd")],
        "no_new_privs": status["NoNewPrivs"].strip(),
        "seccomp": status["Seccomp"].strip(),
        "core": resource.getrlimit(resource.RLIMIT_CORE),
        "memory_max": read("/sys/fs/cgroup/memory.max"),
        "swap_max": read("/sys/fs/cgroup/memory.swap.max"),
        "pids_max": read("/sys/fs/cgroup/pids.max"),
        "cpu_max": read("/sys/fs/cgroup/cpu.max"),
        "interfaces": sorted(os.listdir("/sys/class/net")),
        "root_mount": next(m[3].split(",")[0] for m in mounts if m[1] == "/"),
        "writable_mounts": writable,
        "kernel": os.uname().release,
    }
    try:
        socket.create_connection(("192.0.2.1", 443), timeout=5)
        facts["connect"] = "OPEN"
    except OSError as error:
        facts["connect"] = f"{type(error).__name__} {error.errno}"
    wrong = []
    if os.environ["TRIAL_LOCKED"] == "yes":
        zero = "0" * 16
        wanted = {
            "uid_gid": [10001, 10001], "capabilities": [zero] * 3, "no_new_privs": "1", "seccomp": "2",
            "core": (0, 0), "memory_max": str(4096 * MIB), "swap_max": "0", "pids_max": "512",
            "cpu_max": "400000 100000", "interfaces": ["lo"], "root_mount": "ro", "connect": "OSError 101",
        }
        wrong = [key for key, value in wanted.items() if facts[key] != value]
        for folder in ("/work", "/tmp"):
            options = writable.get(folder, "").split(",")
            wrong += [f"{folder} {o}" for o in ("nosuid", "nodev", "noexec") if o not in options]
    return {"ok": not wrong, "wrong": wrong, **facts}


def step_folders_missing() -> dict:
    """The fixed environment names folders that an empty /work does not have. What does Python do then?"""
    return {"ok": True, "TMPDIR": os.environ["TMPDIR"], "python_uses": tempfile.gettempdir()}


AGE = "--fail-if-cvd-older-than=7"
SPEC_FOLDER = "/signatures/current"  # a link to the folder with the signatures


def clamscan(file: Path, database: str, *more: str) -> tuple[int, str]:
    # The command of part 04, section 20.4. Only the database and the age check change.
    run = subprocess.run(
        ["clamscan", f"--database={database}", "--tempdir=/work/clam", "--no-summary", "--infected",
         "--max-filesize=100M", "--max-scansize=400M", "--max-recursion=17", "--max-scantime=300000",
         "--alert-exceeds-max=yes", *more, str(file)],
        capture_output=True, text=True)
    return run.returncode, (run.stdout + run.stderr).strip()[-300:]


def step_scan() -> dict:
    """clamscan 1.4.6 loads nothing if the database is a link and the age check is on (manager.c, LSTAT)."""
    planted, large, clean = IN / "planted.bin", IN / "large.bin", IN / "pages.pdf"
    planted.write_bytes(b"x" * 1000 + MARKER.encode() + b"x" * 1000)
    with large.open("wb") as stream:
        stream.truncate(101 * MIB)
    results = {}
    for name, database, more in (
        ("as in the specification: link, age check", SPEC_FOLDER, [AGE]),
        ("link with / at the end, age check", SPEC_FOLDER + "/", [AGE]),
        ("real folder, age check", "/signatures/v1", [AGE]),
        ("link, no age check", SPEC_FOLDER, []),
        ("real folder, no age check", "/signatures/v1", []),
    ):
        results[name] = {"planted": clamscan(planted, database, *more), "clean": clamscan(clean, database, *more),
                         "over 100 MB": clamscan(large, database, *more)}
    planted.unlink()
    large.unlink()
    good = results["real folder, no age check"]
    ok = (good["clean"][0] == 0 and good["planted"][0] == 1 and "TEST" in good["planted"][1]
          and good["over 100 MB"][0] == 1 and "Heuristics.Limits" in good["over 100 MB"][1])
    return {"ok": ok, "signatures": "own test signatures, not the official set", "results": results}


def step_render() -> dict:
    import pypdfium2
    document = pypdfium2.PdfDocument(IN / "pages.pdf")
    sizes = []
    for number, page in enumerate(document):
        image = page.render(scale=200 / 72).to_pil()
        image.save(f"/work/out/page-{number + 1}.webp", quality=80)
        sizes.append([*image.size, os.path.getsize(f"/work/out/page-{number + 1}.webp")])
    return {"ok": len(sizes) == 5, "pages_200_dpi": sizes}


def step_tesseract_cli() -> dict:
    version = subprocess.run(["tesseract", "--version"], capture_output=True, text=True).stdout.split("\n")[0]
    languages = subprocess.run(["tesseract", "--list-langs"], capture_output=True, text=True)
    text = subprocess.run(["tesseract", "/work/out/page-1.webp", "stdout", "-l", "deu+eng"], capture_output=True, text=True)
    return {"ok": "TEST-SEITE-1" in text.stdout, "version": version, "languages": languages.stdout.split()[-3:],
            "errors": text.stderr.strip()[-300:]}


def step_tink() -> dict:
    import io
    import tink
    from tink import hybrid, streaming_aead
    hybrid.register()
    streaming_aead.register()
    private = tink.new_keyset_handle(hybrid.hybrid_key_templates.DHKEM_X25519_HKDF_SHA256_HKDF_SHA256_AES_256_GCM)
    sealed = private.public_keyset_handle().primitive(hybrid.HybridEncrypt).encrypt(b"TEST-packet", b"TEST-info")
    opened = private.primitive(hybrid.HybridDecrypt).decrypt(sealed, b"TEST-info")
    key = tink.new_keyset_handle(streaming_aead.streaming_aead_key_templates.AES256_GCM_HKDF_1MB)
    primitive, data = key.primitive(streaming_aead.StreamingAead), b"0" * (3 * MIB)
    path = Path("/work/out/stream")
    with primitive.new_encrypting_stream(path.open("wb"), b"TEST") as stream:
        stream.write(data)
    with primitive.new_decrypting_stream(path.open("rb"), b"TEST") as stream:
        back = stream.read()
    return {"ok": opened == b"TEST-packet" and back == data, "note": "Python with Python only"}


def step_onnx_telemetry() -> dict:
    """ONNX Runtime has telemetry that is on by default. What does it write without and with the switch?"""
    code = ("import onnxruntime as o; o.InferenceSession('/models/RapidOcr/ch_ppocr_mobile_v2.0_cls_mobile.onnx',"
            " providers=['CPUExecutionProvider'])")
    written = {}
    for value in ("0", "1"):
        home = f"/work/out/home{value}"
        os.makedirs(home)
        environment = {**os.environ, "HOME": home, "TMPDIR": home}
        environment.pop("ORT_DISABLE_TELEMETRY", None)
        if value == "1":
            environment["ORT_DISABLE_TELEMETRY"] = "1"
        before = files()
        subprocess.run([sys.executable, "-c", code], env=environment, check=True, capture_output=True)
        written["switched off" if value == "1" else "default"] = sorted(files() - before)
    return {"ok": bool(written["default"]) and not written["switched off"] and os.environ.get("ORT_DISABLE_TELEMETRY") == "1",
            "written": written}


def step_easyocr_alone() -> dict:
    """EasyOCR without docling, one page at 200 dpi (L19)."""
    import easyocr
    import numpy
    from PIL import Image
    reader = easyocr.Reader(["de", "en"], gpu=False, model_storage_directory="/models/EasyOcr", download_enabled=False, verbose=False)
    start = time.monotonic()
    found = reader.readtext(numpy.asarray(Image.open("/work/out/page-1.webp").convert("RGB")), detail=0)
    return {"ok": any("TEST" in x for x in found), "seconds_page": round(time.monotonic() - start, 1), "text": " ".join(found)[:400]}


def words(text: str) -> list[str]:
    return re.findall(r"[^\s|*#]+", text)


def ocr(engine: str, dpi: int = 216) -> dict:
    from docling.datamodel.accelerator_options import AcceleratorDevice, AcceleratorOptions
    from docling.datamodel.base_models import InputFormat
    from docling.datamodel.pipeline_options import (
        EasyOcrOptions, OcrMode, PdfPipelineOptions, RapidOcrOptions, TesseractCliOcrOptions)
    from docling.document_converter import DocumentConverter, PdfFormatOption
    engines = {
        "tesseract": lambda: TesseractCliOcrOptions(lang=["deu", "eng"], scale=dpi / 72, mode=OcrMode.FULL_PAGE),
        "rapidocr": lambda: RapidOcrOptions(lang=["iso:de"], scale=dpi / 72, mode=OcrMode.FULL_PAGE),
        "easyocr": lambda: EasyOcrOptions(lang=["de", "en"], scale=dpi / 72, mode=OcrMode.FULL_PAGE),
    }
    options = PdfPipelineOptions(
        do_ocr=True, do_table_structure=True, ocr_options=engines[engine](),
        accelerator_options=AcceleratorOptions(num_threads=4, device=AcceleratorDevice.CPU))
    start = time.monotonic()
    converter = DocumentConverter(format_options={InputFormat.PDF: PdfFormatOption(pipeline_options=options)})
    converter.initialize_pipeline(InputFormat.PDF)
    loaded = time.monotonic()
    document = converter.convert(IN / "pages.pdf").document
    ended = time.monotonic()
    pages = []
    for number, truth in enumerate(json.loads((IN / "truth.json").read_text())):
        text = document.export_to_markdown(page_no=number + 1, escape_html=False, escape_underscores=False)
        have, found = words(text), 0
        for word in words(truth):
            if word in have:
                have.remove(word)
                found += 1
        pages.append({"words": len(words(truth)), "found": found})
        if found < len(words(truth)):
            pages[-1]["text"] = " ".join(words(text))[:500]
    return {
        "dpi": dpi, "ok": all(p["found"] >= p["words"] / 2 for p in pages), "load_s": round(loaded - start, 1),
        "s_per_page_with_layout": round((ended - loaded) / len(pages), 1), "tables": len(document.tables), "pages": pages}


STEPS = {
    "folders_missing": step_folders_missing, "walls": step_walls, "scan": step_scan, "render": step_render,
    "tesseract_cli": step_tesseract_cli, "tink": step_tink,
    "ocr_tesseract": lambda: ocr("tesseract"), "ocr_rapidocr": lambda: ocr("rapidocr"),
    "onnx_telemetry": step_onnx_telemetry,
    "easyocr_alone": step_easyocr_alone,
    # 216 dpi is the value of docling. It needs more than 4 GiB, so smaller values follow.
    **{f"ocr_easyocr_{dpi}": lambda dpi=dpi: ocr("easyocr", dpi) for dpi in (216, 180)},
}


def files() -> set[str]:
    return {os.path.join(base, name) for root in ("/work", "/tmp", "/dev/shm")
            for base, _, names in os.walk(root) for name in names}


def memory_now() -> tuple[int, int]:
    """Memory of the programs and of the memory folders, in bytes."""
    stat = dict(line.split() for line in read("/sys/fs/cgroup/memory.stat").splitlines())
    return int(stat["anon"]), int(stat["shmem"])


def run_child(name: str) -> tuple[int, str, dict]:
    """Run one step in an own process and watch the memory of the container 10 times per second."""
    peak, done = [0, 0], threading.Event()

    def watch() -> None:
        while not done.wait(0.1):
            peak[:] = map(max, peak, memory_now())

    watcher = threading.Thread(target=watch)
    watcher.start()
    child = subprocess.run([sys.executable, __file__, name], capture_output=True, text=True)
    done.set()
    watcher.join()
    return child.returncode, child.stdout + child.stderr, {
        "peak_programs_mib": round(peak[0] / MIB), "peak_folders_mib": round(peak[1] / MIB)}


def run_all() -> int:
    failed, easyocr_runs = 0, False
    for name in STEPS:
        if name == "walls":
            for folder in (os.environ["HOME"], os.environ["TMPDIR"], "/work/clam", "/work/out"):
                os.makedirs(folder, exist_ok=True)
        before, start = files(), time.monotonic()
        code, output, memory = run_child(name)
        usage = {**memory, "seconds": round(time.monotonic() - start, 1), "left_behind": sorted(files() - before)[:20]}
        line = next((x for x in output.splitlines() if x.startswith("RESULT ")), None)
        result = json.loads(line[7:]) if line else {"ok": False}
        easyocr_runs |= name.startswith("ocr_easyocr") and result["ok"]
        if not result["ok"]:
            # EasyOCR over the memory limit is an answer of the spike. It must run with one of the values.
            failed += not name.startswith(("ocr_easyocr", "easyocr_alone"))
            usage["exit"] = code
            usage["last_lines"] = [x[:300] for x in output.splitlines()[-12:]]
        say(step=name, **result, **usage)
    say(step="memory", peak_mib=round(int(read("/sys/fs/cgroup/memory.peak")) / MIB),
        events=read("/sys/fs/cgroup/memory.events").split("\n"))
    return 0 if easyocr_runs and not failed else 1


if __name__ == "__main__":
    if sys.argv[1] == "all":
        sys.exit(run_all())
    say(**STEPS[sys.argv[1]]())
