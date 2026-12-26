---
upgrade: none
refs: artyomsv/scrivener#225
---
- The service can start a vault session. The secret is only in the cookie `__Host-docvault`, and the
  database holds a copy of the vault key that only this cookie opens. No path uses it yet.
