---
headline: The database gets its first table, and the app shows which release runs
upgrade: config, migration
refs: artyomsv/scrivener#141, artyomsv/scrivener#119, artyomsv/scrivener#163
---
- Run the image once with the command `migrate` before each start of a new version. Set
  `DOCVAULT_DB_MIGRATE_URL`, `DOCVAULT_DB_MIGRATE_CA` and `DOCVAULT_DB_MIGRATE_PASSWORD_FILE` only for this step.
- Set `DOCVAULT_BRAND_NAME` to the name that users see. Without it the service does not start.
- Mount a file that holds only the version of the release and set `DOCVAULT_RELEASE_VERSION_FILE` to its path.
  Without it the app shows `local`.
- `GET /api/public-config` answers without a login: name, languages and version.
- A flag under `docvault.features` that this version does not know stops the start.
