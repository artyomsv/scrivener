---
upgrade: none
refs: artyomsv/scrivener#254
---
- `GET /api/changes` tells a browser which records changed on another device: only the kind, the ID and the version. It never keeps the vault open. The page does not ask for it yet.
