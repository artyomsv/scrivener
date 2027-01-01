---
headline: The service can plan an export of all originals
upgrade: none
refs: artyomsv/scrivener#306
---
- `POST /api/exports` needs an open vault and a fresh check. It cuts the originals into parts of max 1 GB
  and answers with their numbers and sizes. The plan is only in the memory and ends after 4 hours, at a
  restart, at "Lock everywhere", at a logout, at the deletion of the account and at a new export.
- The feature flag `export` is off by default, because nobody can load a part yet.
