---
upgrade: none
refs: artyomsv/scrivener#224
---
- The service can hold max 8 open vaults in memory. Each use of a vault key asks the database for a
  valid session first, and the key is overwritten when the last session ends. No path uses it yet.
