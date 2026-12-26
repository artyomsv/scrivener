"""T-JOB-10: Python gives the same answer as Java for each sample of the job contract."""

import csv
import json
from pathlib import Path

import pytest
from referencing.exceptions import Unresolvable

from docproc.contract import BASE, Contract
from tests.samples import SAMPLES

ROWS = list(csv.DictReader((SAMPLES / "samples.csv").read_text(encoding="utf-8").splitlines()))


def test_the_list_names_each_sample() -> None:
    files = sorted(file.name for file in SAMPLES.glob("*.json"))

    assert files
    assert sorted(row["sample"] for row in ROWS) == files


@pytest.mark.parametrize("row", ROWS, ids=[row["sample"] for row in ROWS])
def test_each_sample_gets_the_answer_of_the_list(contract: Contract, row: dict[str, str]) -> None:
    sample = json.loads((SAMPLES / row["sample"]).read_text(encoding="utf-8"))

    assert contract.faults(row["schema"], sample) == ({row["fault"]} if row["fault"] else set())


def test_a_folder_without_schemas_is_refused(tmp_path: Path) -> None:
    with pytest.raises(FileNotFoundError):
        Contract(tmp_path)


def test_an_unknown_schema_is_not_loaded_from_its_address(tmp_path: Path) -> None:
    schema = {
        "$schema": "https://json-schema.org/draft/2020-12/schema",
        "$id": BASE + "TEST.schema.json",
        "$ref": "other.schema.json",
    }
    (tmp_path / "TEST.schema.json").write_text(json.dumps(schema), encoding="utf-8")

    with pytest.raises(Unresolvable):
        Contract(tmp_path).faults("TEST.schema.json", {})
