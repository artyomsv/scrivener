# Spike 2: virus scan with the official signatures

Throwaway code of E02-09, never merged. Question S2-6 of part 04, section 27.1. CI runs it: `.github/workflows/spike-virus.yml`. The numbers are in the pull request.

| File | Job |
|---|---|
| `Dockerfile`, `freshclam.conf` | Image with `freshclam` and `sigtool`, used only outside of the sandbox |
| `load-signatures.sh` | Loads the official set, checks each file, fills the volume with a new folder and the link `current` |
| `plant_faults.py` | Broken copies of the set. Each must be refused |
| `run-scan.sh` | Starts the image of `spike/ocr-image` with the settings of part 04, section 15.2 |
| `scan_trial.py` | Checks the command, measures it, and runs it together with OCR |

The workflow keeps the signature files in the cache of GitHub. `freshclam` first asks the DNS for the newest version and loads only a file that is new. Do not start the workflow without need.
