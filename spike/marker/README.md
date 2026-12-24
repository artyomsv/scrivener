# Spike 2: search for a marker after an OCR run

Throwaway code of E02-05, never merged. Question S2-2 of part 04, section 27.1. CI runs it: `.github/workflows/spike-marker.yml`. It changes Docker, swap and `core_pattern` of the machine, so it is only for a throwaway runner.

| File | Job |
|---|---|
| `host.py` | Runs as root on the host. `prepare`: own disk for Docker, own swap file, memory folder. `all`: plants the controls, starts the runs, searches |
| `tools.py` | Runs in the locked container. Each tool reads pages with the marker |
| `search.c` | Searches many byte strings in files, disks and swap |

The image and the check of the settings come from `spike/ocr-image`, the pages from a fixed commit of the branch `spike-2-pages`.

What is searched for: the marker with a random end, the marker as each tool read it, bytes out of the scanned pictures, and bytes out of each temporary file. Forms: UTF-8, UTF-16, upper and lower case, hexadecimal, Base64 at three positions; gzip and zstd files are opened. Bytes that belong to a font of the pages are left out, because the image has the same font.

The controls stay in their places during each search. A search without all of its controls is red.
