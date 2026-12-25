---
headline: A logout works also while the login service is down
upgrade: none
refs: artyomsv/scrivener#206
---
- Before, the login in the app ended, but the browser then showed a fault. After a restart of the app
  without the login service, the login stayed.
- The login at the login service itself can stay open. The welcome page then says so.
- Each logout now also deletes the cookie of the vault session.
