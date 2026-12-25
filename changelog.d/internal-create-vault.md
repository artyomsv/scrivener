---
upgrade: none
refs: artyomsv/scrivener#222
---
- `POST /api/vault` makes the empty vault of a user and one line in the access log, and `GET /api/vault`
  shows its state and its unlock methods. A user has one vault: a second request gets `vault_exists`. No
  page uses the two paths yet.
