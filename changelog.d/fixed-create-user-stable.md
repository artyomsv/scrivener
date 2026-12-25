---
headline: Making a login no longer fails by chance, and a failure says why
upgrade: none
refs: artyomsv/scrivener#148
---
- Keycloak refused about 1 of 1800 random passwords by mistake. `deploy/local/create-user.sh` now takes
  another one.
- When no login was made, the script names the request, the status and the error key of Keycloak, or how
  many bytes arrived. It never shows a part of the user.
