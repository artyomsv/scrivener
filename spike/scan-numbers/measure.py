"""One run of one engine over the pages of /work/in/scans.pdf, inside the locked container.

  measure.py <tesseract|rapidocr|rapidocr-no-turn|rapidocr-fast-table|easyocr> <dpi> <page|whole> [last page]

page   the pages go through docling one after the other, as in part 04, section 20.2. Gives a time for each page
whole  docling gets the document as a whole and works on several pages at the same time
rapidocr-no-turn is RapidOCR without its step that turns single lines by 180 degrees (use_cls)
rapidocr-fast-table is the same and the fast mode of the table model
Prints one JSON line for the run and one for each page. The page lines hold the text that the engine read.
"""
import json
import os
import sys
import threading
import time
from pathlib import Path

MIB = 1024 * 1024
CGROUP = Path("/sys/fs/cgroup")
PDF = Path("/work/in/scans.pdf")


def numbers(name: str) -> dict[str, int]:
    return {k: int(v) for k, v in (line.split() for line in (CGROUP / name).read_text().splitlines())}


def machine() -> tuple[float, float]:
    """Busy CPU seconds of the whole Docker machine, and of this container."""
    fields = [int(x) for x in Path("/proc/stat").read_text().split("\n")[0].split()[1:9]]
    busy = (sum(fields) - fields[3] - fields[4]) / os.sysconf("SC_CLK_TCK")
    return busy, numbers("cpu.stat")["usage_usec"] / 1e6


class Memory(threading.Thread):
    """Reads the memory 20 times per second. Programs and folders are added at the same moment."""

    def __init__(self) -> None:
        super().__init__(daemon=True)
        self.peak = {"programs": 0, "folders": 0, "both": 0, "without_file_cache": 0}

    def run(self) -> None:
        while True:
            stat = numbers("memory.stat")
            now = {"programs": stat["anon"], "folders": stat["shmem"], "both": stat["anon"] + stat["shmem"],
                   "without_file_cache": stat["anon"] + stat["shmem"] + stat["kernel"]}
            for key, value in now.items():
                self.peak[key] = max(self.peak[key], value)
            time.sleep(0.05)


def converter(engine: str, dpi: int):
    from docling.datamodel.accelerator_options import AcceleratorDevice, AcceleratorOptions
    from docling.datamodel.base_models import InputFormat
    from docling.datamodel.pipeline_options import (
        EasyOcrOptions, OcrMode, PdfPipelineOptions, RapidOcrOptions, TableFormerMode, TableStructureOptions,
        TesseractCliOcrOptions)
    from docling.datamodel.settings import settings
    from docling.document_converter import DocumentConverter, PdfFormatOption
    settings.debug.profile_pipeline_timings = True
    kinds = {"tesseract": (TesseractCliOcrOptions, ["deu", "eng"]), "rapidocr": (RapidOcrOptions, ["iso:de"]),
             "easyocr": (EasyOcrOptions, ["de", "en"])}
    tables = TableFormerMode.FAST if engine == "rapidocr-fast-table" else TableFormerMode.ACCURATE
    engine, more = (engine[:8], {"use_cls": False}) if engine.startswith("rapidocr-") else (engine, {})
    kind, languages = kinds[engine]
    options = PdfPipelineOptions(
        do_ocr=True, do_table_structure=True, generate_parsed_pages=True,
        table_structure_options=TableStructureOptions(mode=tables),
        ocr_options=kind(lang=languages, scale=dpi / 72, mode=OcrMode.FULL_PAGE, **more),
        accelerator_options=AcceleratorOptions(num_threads=4, device=AcceleratorDevice.CPU))
    made = DocumentConverter(format_options={InputFormat.PDF: PdfFormatOption(pipeline_options=options)})
    made.initialize_pipeline(InputFormat.PDF)
    return made


def cells(page) -> list[list]:
    """Text, confidence 0 to 100, and the four corners in points from the top left corner."""
    found = []
    for cell in page.parsed_page.textline_cells:
        if not cell.from_ocr:
            raise SystemExit("a text that does not come from the engine")
        rect = cell.rect.to_top_left_origin(page.size.height)
        corners = [rect.r_x0, rect.r_y0, rect.r_x1, rect.r_y1, rect.r_x2, rect.r_y2, rect.r_x3, rect.r_y3]
        found.append([cell.text, round(cell.confidence * 100, 1), *(round(c, 2) for c in corners)])
    return found


def times(result) -> dict[str, float]:
    return {key: round(float(item.total()), 3) for key, item in result.timings.items()}


def main() -> None:
    engine, dpi, mode = sys.argv[1], int(sys.argv[2]), sys.argv[3]
    last = int(sys.argv[4]) if len(sys.argv) > 4 else 40
    memory = Memory()
    memory.start()
    before, start = machine(), time.monotonic()
    ready = converter(engine, dpi)
    loaded = time.monotonic()
    lines = []
    if mode == "page":
        for number in range(1, last + 1):
            begin = time.monotonic()
            result = ready.convert(PDF, page_range=(number, number))
            seconds = time.monotonic() - begin
            lines.append({"page": number, "seconds": round(seconds, 2), "times": times(result),
                          "size": [result.pages[0].size.width, result.pages[0].size.height],
                          "cells": cells(result.pages[0]), "markdown": result.document.export_to_markdown()})
            print(json.dumps(lines[-1], ensure_ascii=False), flush=True)
        ended = time.monotonic()
    else:
        result = ready.convert(PDF, page_range=(1, last))
        ended = time.monotonic()
        for page in result.pages:
            print(json.dumps({"page": page.page_no, "cells": cells(page)}, ensure_ascii=False), flush=True)
    after = machine()
    own = after[1] - before[1]
    print(json.dumps({
        "run": engine, "dpi": dpi, "mode": mode, "pages": last, "status": str(result.status),
        "load_s": round(loaded - start, 1), "pages_s": round(ended - loaded, 1),
        "s_per_page": round((ended - loaded) / last, 2), "own_cpu_s": round(own, 1),
        "other_cpus_busy": round((after[0] - before[0] - own) / (ended - start), 1),
        "throttled": numbers("cpu.stat").get("throttled_usec", 0) / 1e6,
        "peak_mib": {k: round(v / MIB) for k, v in memory.peak.items()},
        "kernel_peak_mib": round(int((CGROUP / "memory.peak").read_text()) / MIB),
        "memory_events": numbers("memory.events")}), flush=True)


if __name__ == "__main__":
    main()
