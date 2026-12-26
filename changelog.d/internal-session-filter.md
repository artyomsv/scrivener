---
upgrade: migration
refs: artyomsv/scrivener#226
---
- Each path that needs an open vault now checks the vault session. A cookie with another login ends its
  session. `GET /api/me` has the state `OPEN` and the two end times. No path uses it yet.
- The migration `V9` is written again: the service can change only the times of a session and the state
  of a check. A database that has run the old one must be made again. No real document is stored yet.
