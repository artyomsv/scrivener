"""What more than one test file needs."""

from pathlib import Path

import pytest

from docproc.contract import Contract
from tests.samples import SCHEMAS, Certificate, certificate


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
