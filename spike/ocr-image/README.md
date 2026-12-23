# Spike 2: trial image with three OCR engines

Throwaway code. Never merged, and the image is never pushed. CI builds it: `.github/workflows/spike-ocr-image.yml`.

| File | Job |
|---|---|
| `requirements.in`, `requirements.lock` | Python packages for Linux x86-64 and Python 3.13, pinned with SHA-256 |
| `models.lock` | Each model file: source, version, SHA-256, licence and where the licence is written |
| `models.py` | Gets the models at build time and stops at a wrong hash |
| `Dockerfile` | Target `runtime` is the trial image. Target `pages` only draws the test pages |
| `planted-hash.sh` | Proof: the build stops at a planted wrong hash |
| `check-image.sh` | Size, versions, licences; no forbidden tool and no unlisted model |
| `run-locked.sh`, `check_settings.py` | Container settings of part 04, section 15.2, read back with `docker inspect` |
| `trial.py` | Runs each tool in the locked container |

New lock file: the command is in the first lines of `requirements.lock`. Add the line with the PyTorch CPU index again.
