# Spike 2: trial image with three OCR engines

Throwaway code. Never merged, and the image is never pushed. CI builds it: `.github/workflows/spike-ocr-image.yml`.

| File | Job |
|---|---|
| `requirements.in`, `requirements.lock` | Python packages for Linux x86-64 and Python 3.13, pinned with SHA-256 |
| `models.lock` | Each model file: source, version, SHA-256, licence and where the licence is written |
| `models.py` | Gets the models at build time and stops at a wrong hash |
| `Dockerfile` | Target `runtime` is the trial image |
| `make_signatures.py` | Own test signatures, and dated headers for the age check. No official set, no real virus |
| `planted-hash.sh` | Proof: the build stops at a planted wrong hash |
| `check-image.sh` | Size, versions, licences; no forbidden tool and no unlisted model |
| `run-locked.sh`, `check_settings.py` | Container settings of part 04, section 15.2, read back with `docker inspect` |
| `trial.py` | Runs each tool in the locked container |

The pages are the 5 page set of E02-01. The workflow takes the generator from a fixed commit of the branch `spike-2-pages`.

New lock file: the command is in the first lines of `requirements.lock`. Add the line with the PyTorch CPU index again.
