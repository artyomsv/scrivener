---
headline: Every user can take the vault along as ZIP files, on the page Settings, Export
upgrade: config
refs: artyomsv/scrivener#14
---
- An export has the uploaded files, a table of the documents, the vault with its persons and years, the names
  of the keys, newer values and equal papers, and the own access log. `README.txt` explains it in German and
  English. No part of it needs the app.
- **The files are not encrypted.** The page says so before the button, and it asks for the vault code for each
  new export. Everyone who has the files can read them.
- It does not have everything yet: the text and the values that the app read, the returns, the questions, how
  far the reading of a file is, and the name, email and settings of the login. The page and `README.txt` name
  this.
- The page Account offers the export before a deletion. The privacy page says what works today.
- The feature flag `export` is gone. Other points of this list still name it; they are older.
- **An operator who has set `DOCVAULT_FEATURES_EXPORT` or `docvault.features.export` takes it out before the
  update**, also with the value `false`. Else the service does not start and writes `feature_unknown`. Without
  this name in the configuration there is nothing to do.
- The same is true for two flags that are gone since the set-up and the unlock page: `setup-steps` and
  `unlock-page` (`DOCVAULT_FEATURES_SETUP_STEPS`, `DOCVAULT_FEATURES_UNLOCK_PAGE`).
- If the version before is started again, it has the page only with its flag `export`, which is off without a
  word in the configuration. No data is lost. Take the name out again before the next update.
