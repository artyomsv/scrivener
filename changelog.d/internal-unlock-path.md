---
upgrade: none
refs: artyomsv/scrivener#245
---
- `PUT /api/vault/checks/{checkId}/unlock-key` takes the unlock key of a check with the purpose `UNLOCK`
  and opens the vault. Before that, it tests the key, the list of the unlock methods and the locked content
  of the vault. A wrong key gives `unlock_failed`. A changed vault stays closed and writes a security alarm.
  No path can make a tested unlock method yet, so no user can open a vault yet.
