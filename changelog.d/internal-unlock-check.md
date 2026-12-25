---
upgrade: none
refs: artyomsv/scrivener#230
---
- `POST /api/vault/checks` starts an unlock check for one user, one login and one purpose. It lasts 2
  minutes. After 10 failed checks in 10 minutes the user gets `too_many_requests` and must wait. The path
  for the unlock key does not exist yet, so no check can pass yet, and no page uses the new path.
