---
upgrade: none
refs: artyomsv/scrivener#228
---
- `POST /api/vault` with `restart: true` deletes the own vault in `SETUP` and makes a new one, for a person
  who lost the vault code during the set-up. An `ACTIVE` vault stays as it is and gives `vault_exists`.
