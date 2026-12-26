"""Copies what docproc needs into two new folders. Together they are the whole image (part 04, section 20.1).

    python docproc-root.py <folder for the system> <folder for our packages>

It runs in the build, in the full Debian of the Python image. It takes Python, our packages, the German
locale, the certificates and two users. Then it asks the loader of Debian which libraries these programs
need, and copies them. So a new Python package brings its libraries in the same way. A new program of
Debian (ClamAV) is one more path in PROGRAMS. Nobody builds a second way for them.

Each file of Debian brings the entry of its package and the licence text. Without the entry, the scan for
known faults would not see the library and would be green by mistake. A library of no package stops the
build, and ci/image-parts.sh looks at the finished image.
"""

import re
import shutil
import subprocess
import sys
from os.path import normpath
from pathlib import Path

ROOT = Path("/")
DATABASE = Path("/var/lib/dpkg")
PYTHON = Path("/usr/local/lib/python3.13")
PACKAGES = Path("/opt/venv")
PROGRAMS: list[Path] = []
# Files that no program names: the file and its package. An install wrote some of them, so no package has
# them in its list.
FILES = {
    "/etc/debian_version": "base-files",
    "/etc/ld.so.conf": "libc-bin",
    "/etc/nsswitch.conf": "base-files",
    "/etc/os-release": "base-files",
    "/etc/ssl/certs/ca-certificates.crt": "ca-certificates",
    "/usr/lib/locale/C.utf8": "libc-bin",
    "/usr/lib/locale/locale-archive": "locales",
    "/usr/lib/ssl/openssl.cnf": "openssl",
    "/usr/share/common-licenses": "base-files",
}
# Parts of Python for a screen, a terminal or a database, and its own tests. Nothing here uses them.
UNUSED = (
    "config-3.13*",
    "curses",
    "dbm",
    "ensurepip",
    "idlelib",
    "site-packages",
    "sqlite3",
    "test",
    "tkinter",
    "turtle.py",
    "turtledemo",
    "lib-dynload/_ctypes_test*",
    "lib-dynload/_curses*",
    "lib-dynload/_dbm*",
    "lib-dynload/_gdbm*",
    "lib-dynload/_sqlite3*",
    "lib-dynload/_test*",
    "lib-dynload/_tkinter*",
    "lib-dynload/readline*",
    "lib-dynload/xx*",
)
USERS = ("root", "docproc")


def stop(text: str) -> None:
    sys.exit(f"docproc-root: {text}")


def real_folder(file: Path) -> Path:
    """The file below its real folder. Debian lists "/lib/a" and stores "/usr/lib/a"."""
    return file.parent.resolve() / file.name


def copy(source: Path, new: Path) -> None:
    """A link stays a link, and its target comes too."""
    source = real_folder(source)
    target = new / source.relative_to(ROOT)
    target.parent.mkdir(parents=True, exist_ok=True)
    if source.is_symlink():
        if not target.is_symlink():
            target.symlink_to(source.readlink())
        copy(Path(normpath(source.parent / source.readlink())), new)
    elif source.is_dir():
        shutil.copytree(source, target, symlinks=True, dirs_exist_ok=True)
    elif not target.exists():
        shutil.copy2(source, target)


def copy_python(new: Path, packages: Path) -> None:
    for name in ("python3.13", "python3", "python"):
        copy(Path("/usr/local/bin", name), new)
    copy(PYTHON.parent / "libpython3.13.so.1.0", new)
    copy(PYTHON, new)
    for pattern in UNUSED:
        for file in (new / PYTHON.relative_to(ROOT)).glob(pattern):
            if file.is_dir():
                shutil.rmtree(file)
            else:
                file.unlink()
    copy(PACKAGES, packages)
    # The start programs of the packages. Nobody calls them.
    for file in (packages / PACKAGES.relative_to(ROOT) / "bin").iterdir():
        if not file.name.startswith("python"):
            file.unlink()


def programs(folder: Path) -> list[Path]:
    """The programs and libraries in the folder, with their place in this system."""
    found = []
    for file in folder.rglob("*"):
        if file.is_file() and not file.is_symlink():
            with file.open("rb") as content:
                if content.read(4) == b"\x7fELF":
                    found.append(ROOT / file.relative_to(folder))
    return found


def libraries(needed_by: list[Path]) -> set[Path]:
    """The libraries of Debian that they need. The loader follows also the libraries of a library."""
    found = set()
    for file in needed_by:
        answer = subprocess.run(["ldd", file], capture_output=True, text=True, check=False).stdout
        if "not found" in answer:
            stop(f"{file} needs a library that is missing:\n{answer}")
        found |= {Path(name) for name in re.findall(r"(/\S+) \(0x", answer)}
    return {one for one in found if not one.is_relative_to("/usr/local") and not one.is_relative_to("/opt")}


def owners() -> dict[Path, str]:
    """The package of each file of Debian."""
    found = {}
    for file in (DATABASE / "info").glob("*.list"):
        for name in file.read_text().splitlines():
            found[real_folder(Path(name))] = file.stem
    return found


def copy_licence(package: str, owner: dict[Path, str], new: Path) -> str:
    """Copies the licence text and gives the package that holds it. It can be another one of this source."""
    folder = Path("/usr/share/doc", package.partition(":")[0])
    if folder.is_symlink():
        link = new / folder.relative_to(ROOT)
        link.parent.mkdir(parents=True, exist_ok=True)
        link.symlink_to(folder.readlink())
    text = folder.resolve() / "copyright"
    copy(text, new)
    return owner[text]


def write_entries(packages: set[str], new: Path) -> None:
    """The entry of each package, and the hashes of its files that are here."""
    target = new / DATABASE.relative_to(ROOT)
    (target / "info").mkdir(parents=True)
    entries = {}
    for entry in (DATABASE / "status").read_text().split("\n\n"):
        if name := re.search(r"^Package: (.+)$", entry, re.MULTILINE):
            entries[name[1]] = entry.strip("\n") + "\n"
    names = sorted(packages)
    (target / "status").write_text("\n".join(entries[one.partition(":")[0]] for one in names))
    for package in names:
        lines = (DATABASE / "info" / f"{package}.md5sums").read_text().splitlines(keepends=True)
        here = [line for line in lines if (new / line.rstrip("\n").split("  ", 1)[1]).is_file()]
        (target / "info" / f"{package}.md5sums").write_text("".join(here))


def copy_debian(new: Path, needed_by: list[Path]) -> None:
    owner = owners()
    packages = set(FILES.values())
    for name in FILES:
        copy(Path(name), new)
    copy(Path("/etc/ld.so.conf.d"), new)
    # Python looks here for the public certificates.
    (new / "usr/lib/ssl/cert.pem").symlink_to("/etc/ssl/certs/ca-certificates.crt")

    # A program can load other parts of the C library by name, so all of them come.
    wanted = [
        file
        for file, package in owner.items()
        if package == "libc6:amd64" and re.search(r"\.so(\.|$)", file.name)
        if file.is_file() and "gconv" not in file.parts
    ]
    for file in (*wanted, *PROGRAMS, *libraries(needed_by + PROGRAMS)):
        real = file.resolve()
        if real not in owner:
            stop(f"{real} belongs to no package")
        packages.add(owner[real])
        copy(file, new)
    packages |= {copy_licence(package, owner, new) for package in packages}
    write_entries(packages, new)
    print(f"docproc-root: {len(packages)} packages: {' '.join(sorted(packages))}")


def main(new: Path, packages: Path) -> None:
    for name in ("bin", "lib", "lib64", "sbin"):
        (new / "usr" / name).mkdir(parents=True)
        (new / name).symlink_to(f"usr/{name}")
    copy_python(new, packages)
    copy_debian(new, programs(new) + programs(packages))
    for name in ("etc/passwd", "etc/group"):
        rows = (ROOT / name).read_text().splitlines(keepends=True)
        (new / name).write_text("".join(row for row in rows if row.split(":")[0] in USERS))
    (new / "work").mkdir()
    (new / "tmp").mkdir()
    (new / "tmp").chmod(0o1777)
    subprocess.run(["ldconfig", "-X", "-r", new], check=True)
    shutil.rmtree(new / "var/cache", ignore_errors=True)


main(Path(sys.argv[1]), Path(sys.argv[2]))
