"""The virus scan of SCAN (part 04, section 20.4). A file is clean only with a proof that the scan worked."""

import tarfile
import time
import zlib
from contextlib import closing
from datetime import UTC, datetime
from pathlib import Path

from docproc import signature_set
from docproc.job import JobFailed
from docproc.packet import Packet
from docproc.scan import Clean
from docproc.worker_process import Worker, WorkerDied, lines

FOLDER = Path("/signatures/current")
WORKER = "docproc.virus_worker"

MAX_MEMORY = 2 * 1024**3
MAX_ANSWER = 64 * 1024
MAX_AGE = 7 * 86_400  # L40
# clamscan ends its scan of one file after 300 s with the name of a limit. The rest is for its start.
SECONDS = 320
VERSION_SECONDS = 20

_HEADER = 512
_LIMIT = "Heuristics.Limits"  # so the file was not scanned completely
_LOCKED = "Heuristics.Encrypted"  # a file, or a packed file inside of it, that clamscan cannot open
_FOUND = " FOUND"
_VIRUS_FOUND = 1  # the exit code of clamscan. The marker is a "virus" in each good run

# The EICAR text, which each scanner must find. In two parts, so no scanner finds this file.
_MARKER = (
    r"X5O!P%@AP[4\PZX54(P^)7CC)7}$EICAR-STANDARD-",
    r"ANTIVIRUS-TEST-FILE!$H+H*",
)


class ClamScan:
    """Gets the folder of the signatures, or a link to it."""

    def __init__(self, folder: Path = FOLDER, worker: str = WORKER) -> None:
        self._folder = folder
        self._worker = worker

    def __call__(self, packet: Packet, file: Path) -> Clean:
        """Raises JobFailed, or says that the file is clean."""
        del packet
        if _is_empty(file):
            raise JobFailed("file_type_refused")
        # The link can move at any time. So all steps use the folder that it names now.
        folder = _folder(self._folder)
        before = _files_of(folder)
        made = _date_of(folder)
        work = file.parent.parent
        marker = work / "marker"
        marker.write_text("".join(_MARKER), encoding="ascii")
        version = self._version()
        words = (
            f"--database={folder}/",
            f"--tempdir={work / 'clam'}",
            "--no-summary",
            "--max-filesize=100M",
            "--max-scansize=400M",
            "--max-recursion=17",
            "--max-scantime=300000",
            "--alert-exceeds-max=yes",
            # Over these limits clamscan leaves out a step and says nothing. So no file may reach them
            # before --max-filesize, which gives an alert.
            "--max-htmlnormalize=100M",
            "--max-htmlnotags=100M",
            "--max-scriptnormalize=100M",
            "--max-embeddedpe=100M",
            # Without these two it scans the locked bytes and says OK.
            "--alert-encrypted-doc=yes",
            "--alert-encrypted-archive=yes",
            *signature_set.OPTIONS,
            marker,
            file,
        )
        said = self._lines(*words, seconds=SECONDS, end_code=_VIRUS_FOUND)
        if _files_of(folder) != before:
            raise JobFailed("internal_error")
        check(said, marker, file)
        marker.unlink()
        return Clean({"name": "ClamAV", "version": version}, _text_of(made))

    def _version(self) -> str:
        """Like "ClamAV 1.4.6". With signatures at the usual place, a date would follow."""
        said = self._lines("--version", seconds=VERSION_SECONDS)
        name, _, version = said[0].partition(" ") if len(said) == 1 else ("", "", "")
        if name != "ClamAV" or not version.replace(".", "").isdecimal():
            raise JobFailed("internal_error")
        return version

    def _lines(self, *words: object, seconds: int, end_code: int = 0) -> list[str]:
        worker = Worker(self._worker, MAX_MEMORY, *words, max_bytes=MAX_ANSWER, end_code=end_code)
        with closing(worker):
            try:
                end = time.monotonic() + seconds
                return [line.decode() for line in lines(worker, seconds, seconds, end)]
            except (WorkerDied, UnicodeDecodeError) as error:
                raise JobFailed("internal_error") from error


def check(said: list[str], marker: Path, file: Path) -> None:
    """One line for each file, or more. Ends well only for: marker found, file OK."""
    names: dict[Path, list[str]] = {marker: [], file: []}
    for line in said:
        for path, found in names.items():
            if line.startswith(f"{path}: "):
                found.append(line.removeprefix(f"{path}: "))
                break
        else:
            raise JobFailed("internal_error")
    if not names[marker] or not all(map(_is_virus, names[marker])):
        raise JobFailed("internal_error")
    if names[file] == ["OK"]:
        return
    if not names[file] or not all(one.endswith(_FOUND) for one in names[file]):
        raise JobFailed("internal_error")
    if any(map(_is_virus, names[file])):
        raise JobFailed("virus_found")
    locked = all(one.startswith(_LOCKED) for one in names[file])
    raise JobFailed("file_has_password" if locked else "file_damaged")


def _is_virus(text: str) -> bool:
    return text.endswith(_FOUND) and not text.startswith((_LIMIT, _LOCKED))


def _is_empty(file: Path) -> bool:
    try:
        return file.stat().st_size == 0
    except OSError as error:
        raise JobFailed("internal_error") from error


def _folder(link: Path) -> Path:
    try:
        return link.resolve(strict=True)
    except OSError as error:
        raise JobFailed("internal_error") from error


def _files_of(folder: Path) -> set[tuple[str, int, int, int]]:
    """Name, number, size and time of the last change of the folder and each file of a complete set.

    Nothing else may be in the folder: no file, no link, no folder. The time of the folder also shows a
    file that came and went. Nobody can set these times by hand.
    """
    try:
        files = list(folder.iterdir())
        states = {file.name: file.lstat() for file in (folder, *files)}
    except OSError as error:
        raise JobFailed("internal_error") from error
    if sorted(one.name for one in files) != sorted(signature_set.NAMES):
        raise JobFailed("internal_error")
    if not all(one.is_file() and not one.is_symlink() for one in files):
        raise JobFailed("internal_error")
    if not all(map(_has_own_name, files)):
        raise JobFailed("internal_error")
    return {(name, one.st_ino, one.st_size, one.st_ctime_ns) for name, one in states.items()}


def _has_own_name(file: Path) -> bool:
    """The makers sign the content but not its name. So main.cvd could stand there as daily.cvd.

    After the header comes a packed archive: a licence, then files with the name of the set.
    """
    if file.suffix != ".cvd":
        return True
    try:
        with file.open("rb") as content:
            content.seek(_HEADER)
            with tarfile.open(fileobj=content, mode="r|gz") as archive:
                first = next((one.name for one in archive if one.name != "COPYING"), "")
    except (OSError, EOFError, tarfile.TarError, zlib.error):
        return False
    return Path(first).stem == file.stem


def _date_of(folder: Path) -> int:
    """The ninth field of the header: when the makers made the file, in seconds since 1970."""
    try:
        with (folder / signature_set.DATED).open("rb") as file:
            fields = file.read(_HEADER).split(b":")
        made = int(fields[8]) if fields[8].strip().isdigit() else 0
    except (OSError, IndexError) as error:
        raise JobFailed("internal_error") from error
    age = time.time() - made
    if made <= 0 or age < -86_400:
        raise JobFailed("internal_error")
    if age > MAX_AGE:
        raise JobFailed("signatures_too_old")
    return made


def _text_of(made: int) -> str:
    return datetime.fromtimestamp(made, UTC).strftime("%Y-%m-%dT%H:%M:%SZ")
