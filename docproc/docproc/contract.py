"""The JSON schemas of the job contract (part 04, section 10). Java reads the same files."""

import json
from pathlib import Path

from jsonschema import Draft202012Validator
from referencing import Registry, Resource

BASE = "https://docvault.invalid/contract/v1/"


class Contract:
    """All schemas of one folder. They come only from there, never from an address."""

    def __init__(self, folder: Path) -> None:
        files = sorted(folder.glob("*.schema.json"))
        if not files:
            raise FileNotFoundError(f"No schema in {folder}")
        schemas = [json.loads(file.read_text(encoding="utf-8")) for file in files]
        for schema in schemas:
            Draft202012Validator.check_schema(schema)
        self._registry = Registry().with_resources(
            (schema["$id"], Resource.from_contents(schema)) for schema in schemas
        )

    def faults(self, place: str, value: object) -> set[str]:
        """Keyword and place of each fault, for example "type /attempt". It never holds a value.

        The place is a file name, or a file name with "#" and a path inside of the file.
        """
        validator = Draft202012Validator({"$ref": BASE + place}, registry=self._registry)
        return {
            f"{error.validator} {''.join(f'/{step}' for step in error.absolute_path)}"
            for error in validator.iter_errors(value)
        }
