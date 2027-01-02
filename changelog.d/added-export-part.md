---
headline: The service can send a part of an export as a ZIP file
upgrade: none
refs: artyomsv/scrivener#308
---
- `GET /api/exports/{exportId}/parts/{part}` sends the originals of one part, one after the other, with the
  hash of each file in `SHA256SUMS`. A part that has started may finish after a lock, and the next one needs
  an open vault.
- Each original of the plan is whole in the ZIP, or `missing.csv` names it with the reason, or the connection
  is cut. One user loads one part at a time.
- The feature flag `export` stays off by default, because the tables, the texts and the page are missing.
