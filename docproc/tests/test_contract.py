"""T-JOB-10: Python gives the same answer as Java for each sample of the job contract."""

import csv
import json
import tempfile
import unittest
from pathlib import Path

from referencing.exceptions import Unresolvable

from docproc.contract import BASE, Contract

MODULE = Path(__file__).parents[2] / "job-contract" / "src"
SCHEMAS = MODULE / "main" / "resources" / "contract" / "v1"
SAMPLES = MODULE / "test" / "resources" / "samples"


class ContractTest(unittest.TestCase):
    def test_each_sample_gets_the_answer_of_the_list(self) -> None:
        contract = Contract(SCHEMAS)
        with (SAMPLES / "samples.csv").open(encoding="utf-8", newline="") as file:
            rows = list(csv.DictReader(file))

        self.assertEqual(
            sorted(row["sample"] for row in rows),
            sorted(file.name for file in SAMPLES.glob("*.json")),
        )
        for row in rows:
            with self.subTest(row["sample"]):
                sample = json.loads((SAMPLES / row["sample"]).read_text(encoding="utf-8"))
                expected = {row["fault"]} if row["fault"] else set()
                self.assertEqual(expected, contract.faults(row["schema"], sample))

    def test_a_folder_without_schemas_is_refused(self) -> None:
        with tempfile.TemporaryDirectory() as folder, self.assertRaises(FileNotFoundError):
            Contract(Path(folder))

    def test_an_unknown_schema_is_not_loaded_from_its_address(self) -> None:
        with tempfile.TemporaryDirectory() as folder:
            schema = {"$id": BASE + "TEST.schema.json", "$ref": "other.schema.json"}
            schema["$schema"] = "https://json-schema.org/draft/2020-12/schema"
            (Path(folder) / "TEST.schema.json").write_text(json.dumps(schema), encoding="utf-8")

            with self.assertRaises(Unresolvable):
                Contract(Path(folder)).faults("TEST.schema.json", {})


if __name__ == "__main__":
    unittest.main()
