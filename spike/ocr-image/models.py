"""Get and check the model files of models.lock. Standard library only.

fetch <lock> <folder> <site-packages>   get each file, stop at the first wrong hash, then check
check <lock> <folder>                   each listed file is right and no other file is there
strays <folder> <root>...               no file that looks like a model outside of <folder>
"""
import hashlib
import io
import os
import shutil
import sys
import time
import tomllib
import urllib.request
import zipfile
from pathlib import Path

MODEL_ENDINGS = (".onnx", ".pth", ".pt", ".safetensors", ".traineddata", ".tflite", ".ckpt", ".gguf")
NEEDED = ("file", "source", "version", "sha256", "size", "licence", "licence_source")


def stop(text: str) -> None:
    sys.exit(f"MODEL CHECK FAILED: {text}")


def read_lock(path: str) -> list[dict]:
    models = tomllib.loads(Path(path).read_text("utf-8")).get("model", [])
    if not models:
        stop("the lock file is empty")
    for model in models:
        for key in NEEDED:
            if not model.get(key):
                stop(f"{model.get('file')}: no {key}")
    return models


def compare(name: str, data_hash: str, wanted: str) -> None:
    if data_hash != wanted:
        stop(f"wrong hash for {name}: lock {wanted}, file {data_hash}")


def sha(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def download(url: str) -> bytes:
    # Only a network fault is tried again. A wrong hash never is.
    for attempt in range(4):
        try:
            with urllib.request.urlopen(url, timeout=120) as answer:
                return answer.read()
        except OSError as error:
            if attempt == 3:
                stop(f"no download of {url}: {error}")
            time.sleep(20 * (attempt + 1))
    raise AssertionError


def fetch(lock: str, folder: str, packages: str) -> None:
    for model in read_lock(lock):
        name = model["file"]
        if "taken_from" in model:
            inside = Path(packages, model["taken_from"])
            data = inside.read_bytes()
            inside.unlink()
        else:
            data = download(model["source"])
        if "archive_sha256" in model:
            compare(f"archive of {name}", hashlib.sha256(data).hexdigest(), model["archive_sha256"])
            data = zipfile.ZipFile(io.BytesIO(data)).read(Path(name).name)
        compare(name, hashlib.sha256(data).hexdigest(), model["sha256"])
        target = Path(folder, name)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)
        print("ok", name, len(data), flush=True)
    shutil.copy(lock, Path(folder, "models.lock"))
    check(lock, folder)


def check(lock: str, folder: str) -> None:
    listed = {"models.lock"}
    for model in read_lock(lock):
        path = Path(folder, model["file"])
        if not path.is_file():
            stop(f"{model['file']} is missing")
        compare(model["file"], sha(path), model["sha256"])
        if path.stat().st_size != model["size"]:
            stop(f"wrong size for {model['file']}")
        listed.add(model["file"])
    for base, _, names in os.walk(folder):
        for name in names:
            found = Path(base, name).relative_to(folder).as_posix()
            if found not in listed:
                stop(f"{found} is not in the lock file")
    print(f"{len(listed) - 1} model files are right, no other file")


def strays(folder: str, *roots: str) -> None:
    found = []
    for root in roots:
        for base, folders, names in os.walk(root):
            folders[:] = [f for f in folders if os.path.join(base, f) not in ("/proc", "/sys", "/dev", folder)]
            for name in names:
                # Python itself uses the ending .pth for path files, only directly in site-packages.
                path_file = name.endswith(".pth") and base.endswith("/site-packages")
                if name.endswith(MODEL_ENDINGS) and not path_file:
                    found.append(os.path.join(base, name))
    if found:
        stop("model files outside of the lock: " + ", ".join(found))
    print("no model file outside of", folder)


if __name__ == "__main__":
    {"fetch": fetch, "check": check, "strays": strays}[sys.argv[1]](*sys.argv[2:])
