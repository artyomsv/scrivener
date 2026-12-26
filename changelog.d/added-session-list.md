---
headline: A person can see all open vault sessions, end one of them, and stay open for longer
upgrade: none
refs: artyomsv/scrivener#253
---
- `GET /api/vault/sessions` lists the vault sessions of the user with device type, start, last activity and
  both end times. `DELETE /api/vault/sessions/{sessionId}` ends one of them. Both need only the login.
- `POST /api/vault/activity` moves the end by idle time after an action of the person. It never moves the
  end by total time. The page for the list comes later.
