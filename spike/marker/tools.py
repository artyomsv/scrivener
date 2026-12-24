"""Runs in the locked container: each tool of the trial image reads the pages with the marker.

normal   each tool once
killed   Tesseract, then RapidOCR again and again until the host kills the container
memory   Tesseract, then PID 1 fills the memory with page content until the kernel kills it
crash    a worker with the text of the pages in memory ends with a core signal

Standard output goes to a memory folder of the host. One JSON text per line: start and end of a step, the marker
as each tool read it, and 48 bytes out of each temporary file. The host searches for these bytes too.
"""
import base64
import json
import os
import re
import subprocess
import sys
import threading
import time
from pathlib import Path

IN, OUT = Path("/work/in"), Path("/work/out")
SCAN, TEXT, PICTURE = IN / "scan.pdf", IN / "text.pdf", IN / "page.jpg"
lock = threading.Lock()


def say(**values: object) -> None:
  with lock:
    print("LINE " + json.dumps(values), flush=True)


def clamscan() -> str:
  answers = []
  for file in (SCAN, TEXT, PICTURE):
    # Part 04, section 20.4, but with "/" after the link (E02-04), and own signatures have no date to check.
    run = subprocess.run(
      ["clamscan", "--database=/signatures/current/", "--tempdir=/work/clam", "--no-summary", "--infected",
       "--max-filesize=100M", "--max-scansize=400M", "--max-recursion=17", "--max-scantime=300000",
       "--alert-exceeds-max=yes", str(file)], capture_output=True, text=True)
    if run.returncode:
      raise RuntimeError(f"clamscan {run.returncode} {run.stderr[-200:]}")
    answers.append(run.stdout + run.stderr)
  return "".join(answers)


def pypdfium2() -> str:
  import pypdfium2 as pdfium
  for number, page in enumerate(pdfium.PdfDocument(SCAN)):
    page.render(scale=200 / 72).to_pil().save(OUT / f"page-{number + 1}.webp", quality=80)
  return "\n".join(page.get_textpage().get_text_bounded() for page in pdfium.PdfDocument(TEXT))


def tesseract() -> str:
  subprocess.run(["tesseract", str(OUT / "page-1.webp"), str(OUT / "tesseract"), "-l", "deu+eng"], check=True)
  return (OUT / "tesseract.txt").read_text()


def docling(engine: str) -> str:
  from docling.datamodel.accelerator_options import AcceleratorDevice, AcceleratorOptions
  from docling.datamodel.base_models import InputFormat
  from docling.datamodel.pipeline_options import (
    EasyOcrOptions, OcrMode, PdfPipelineOptions, RapidOcrOptions, TesseractCliOcrOptions)
  from docling.document_converter import DocumentConverter, PdfFormatOption
  from docling_core.types.doc import ContentLayer
  engines = {
    "tesseract": lambda: TesseractCliOcrOptions(lang=["deu", "eng"], scale=3, mode=OcrMode.FULL_PAGE),
    "rapidocr": lambda: RapidOcrOptions(lang=["iso:de"], scale=3, mode=OcrMode.FULL_PAGE),
    "easyocr": lambda: EasyOcrOptions(lang=["de", "en"], scale=2.5, mode=OcrMode.FULL_PAGE),
  }
  options = PdfPipelineOptions(
    do_ocr=engine != "none", do_table_structure=True,
    **({} if engine == "none" else {"ocr_options": engines[engine]()}),
    accelerator_options=AcceleratorOptions(num_threads=4, device=AcceleratorDevice.CPU))
  converter = DocumentConverter(format_options={InputFormat.PDF: PdfFormatOption(pipeline_options=options)})
  document = converter.convert(TEXT if engine == "none" else SCAN).document
  return document.export_to_markdown(
    escape_html=False, escape_underscores=False, included_content_layers={ContentLayer.BODY, ContentLayer.FURNITURE})


def crash() -> str:
  text = pypdfium2()
  os.kill(os.getpid(), 11)
  return text


STEPS = {
  "clamscan": clamscan, "pypdfium2": pypdfium2, "tesseract": tesseract, "crash": crash,
  "docling-text-layer": lambda: docling("none"),
  **{f"docling-{engine}": lambda engine=engine: docling(engine) for engine in ("tesseract", "rapidocr", "easyocr")},
}


def planted() -> None:
  """Control for the list of files: a refused write, a write to /dev/shm, and a file that lives for a moment."""
  try:
    Path("/opt/venv/TEST-planted-root").write_text("TEST")
    say(planted="the root is writable")
  except OSError as error:
    say(planted=error.errno)
  Path("/dev/shm/TEST-planted-shm").write_text("TEST")
  os.unlink("/dev/shm/TEST-planted-shm")
  Path("/work/tmp/TEST-planted-short").write_text("TEST")
  os.unlink("/work/tmp/TEST-planted-short")


def sample_files(done: threading.Event) -> None:
  seen: dict[str, set[int]] = {}
  while not done.wait(0.02):
    for root in ("/work", "/tmp", "/dev/shm"):
      for base, _, names in os.walk(root):
        for name in names:
          path = os.path.join(base, name)
          try:
            size = os.stat(path).st_size
            sizes = seen.setdefault(path, set())
            if path.startswith("/work/in/") or size < 200 or size in sizes or len(sizes) == 3:
              continue
            with open(path, "rb") as stream:
              for place in (size // 3, size * 2 // 3):
                stream.seek(place)
                data = stream.read(48)
                if len(data) == 48 and len(set(data)) >= 20:
                  sizes.add(size)
                  say(sample=base64.b64encode(data).decode(), path=path, size=size)
          except OSError:
            continue  # the file is gone


def run(step: str) -> None:
  say(start=step, t=time.time())
  child = subprocess.run([sys.executable, __file__, "step", step], capture_output=True, text=True, timeout=2400)
  output = (child.stdout + child.stderr).splitlines()
  answer = next((json.loads(x[5:]) for x in output if x.startswith("LINE ")), {})
  messages = [x for x in output if not x.startswith("LINE ")]
  say(end=step, t=time.time(), code=child.returncode, message_lines=len(messages),
      messages_hold_marker=any("CANARY" in x for x in messages), **answer,
      **({"last_messages": messages[-5:]} if child.returncode else {}))


def main(mode: str) -> None:
  for folder in (os.environ["HOME"], os.environ["TMPDIR"], "/work/clam", OUT):
    os.makedirs(folder, exist_ok=True)
  done = threading.Event()
  sampler = threading.Thread(target=sample_files, args=(done,), daemon=True)
  sampler.start()
  planted()
  if mode == "normal":
    for step in STEPS:
      if step != "crash":
        run(step)
  elif mode == "killed":
    run("clamscan")
    run("pypdfium2")
    run("docling-tesseract")
    while True:
      run("docling-rapidocr")
  elif mode == "memory":
    run("pypdfium2")
    run("tesseract")
    page, blocks = TEXT.read_bytes(), []
    say(start="fill", t=time.time())
    while True:
      blocks.append(bytearray(page * (32 * 1024 * 1024 // len(page))))
  elif mode == "crash":
    run("crash")
  done.set()
  sampler.join()
  say(left=sorted(os.path.join(b, n) for r in ("/work", "/tmp", "/dev/shm") for b, _, names in os.walk(r) for n in names))


if __name__ == "__main__":
  if sys.argv[1] == "step":
    text = STEPS[sys.argv[2]]()
    say(marker_words=re.findall(r"\S*CANARY\S*", text))
  else:
    main(sys.argv[1])
