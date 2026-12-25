---
upgrade: none
refs: artyomsv/scrivener#183
---
- `GET /api/me` tells the page who is logged in, with the roles, the language and the state of the vault. The first call after the first login makes the user row. The name and the email of the login are only shown, never stored or logged.
- A login token without `sub` or `sid` counts as no login on each path.
