---
headline: An export has the vault, the persons, the years and the names of the keys
upgrade: none
refs: artyomsv/scrivener#1578
---
- Part 1 has `data/vault.json`, and the same as the table `data/vault.csv` with words in German and English:
  name and place of the vault, persons, years with their marks, names of the keys, newer values, and which
  documents are the same paper. No key is in it.
- `data/documents.csv` has the new column `person_id`, because two persons can have the same name.
- `README.txt` has the number of entries that do not open. `export.json` has it as `unopened`.
- `README.txt` explains an empty property, and says that the reading state of an upload is not in the export.
- The feature flag `export` stays off by default.
