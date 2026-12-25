---
headline: A short stop of the login service no longer logs people out
upgrade: none
refs: artyomsv/scrivener#206
---
- Before, a login ended when Keycloak did not answer for a moment after the first 5 minutes. Now the
  app says that the login service does not answer, and the login goes on when it is back.
- Before, a logout in the last minute of each 5 minutes failed and the person stayed logged in.
