---
headline: Three new security alarms for the keys of a vault
upgrade: none
refs: artyomsv/scrivener#289
---

- The technical log can show the new kinds `old_key_left`, `old_row_unreadable` and `vault_epoch_wrong`. They say that a key or an epoch in the database is not as the service wrote it. They do not depend on a feature flag.
- The runbook R06 says for each kind what to do.
