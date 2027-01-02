---
headline: The page Settings, Export exists. Its feature flag is off, so nobody sees it yet
upgrade: none
refs: artyomsv/scrivener#311
---
- With the feature flag `export` on, a person confirms with the vault code, gets the list of parts and
  loads them one by one as ZIP files. The page says before the button that the files are not encrypted, and
  what the export does not have yet.
- The page says that a download has started, never that it is done: an app cannot see that. It says how the
  person finds out, and how to see if an uploaded file is missing in the export.
- After a lock, a part that runs can finish. The unlock page says that the next one waits for an unlock.
- The new path `GET /api/exports/{exportId}` says if the list is still good and if a part runs. So no
  download starts when its answer would be an error.
- Do not turn the flag on for real papers. The export does not have everything yet
  (artyomsv/scrivener#1578).
- The topic Export is no more in the settings as long as its flag is off.
