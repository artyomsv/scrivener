---
upgrade: migration
refs: artyomsv/scrivener#227
---
- `POST /api/vault/lock` ends the vault session of this browser (`THIS`) or all sessions of the user (`ALL`).
  A logout ends the vault sessions of its login, and `SessionSweep` deletes the sessions whose time is over
  every 30 seconds. Each of them gets a line `VAULT_LOCKED` with its reason in the access log. An unlock that
  fails after its transaction has the new reason `UNLOCK_FAILED`.
- Make the local database new before the start of this version, because the first migration files changed.
  This is possible until the first release, and no real document is stored yet.
