"""What more than one test file needs."""

import shutil
from collections.abc import Iterator
from pathlib import Path

import pytest

from docproc.contract import Contract
from tests.samples import MEASURED, SCHEMAS, Certificate, certificate


def pytest_terminal_summary(terminalreporter: pytest.TerminalReporter) -> None:
    for line in MEASURED:
        terminalreporter.write_line(f"measured: {line}")


@pytest.fixture(autouse=True)
def no_file_stays(tmp_path: Path) -> Iterator[None]:
    """Deletes the files of each test at its end, also of a red one: in the image they are in memory.

    pytest keeps them until the end of the run, or with another setting those of the red tests.
    """
    yield
    shutil.rmtree(tmp_path)


@pytest.fixture(scope="session")
def contract() -> Contract:
    return Contract(SCHEMAS)


@pytest.fixture(scope="session")
def certificates(tmp_path_factory: pytest.TempPathFactory) -> Path:
    return tmp_path_factory.mktemp("TEST-certificates")


@pytest.fixture(scope="session")
def unit(certificates: Path) -> Certificate:
    return certificate(certificates, "unit")


@pytest.fixture(scope="session")
def other_unit(certificates: Path) -> Certificate:
    return certificate(certificates, "other-unit")
