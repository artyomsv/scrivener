---
upgrade: migration
refs: artyomsv/scrivener#236
---
- During the set-up, a recovery key that was enrolled but not tested can be replaced. The vault gets a new
  key in the same transaction, so the old paper opens nothing. The person confirms it with the vault code.
- Make the local database new before the start of this version, because `V3__vault_keys.sql` and
  `V9__session_tables.sql` changed. This is possible until the first release, and
  no real document is stored yet. The way back to the older version is a restore of its database.
