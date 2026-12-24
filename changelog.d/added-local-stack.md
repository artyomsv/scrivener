---
headline: The local stack starts the app and its login with a second factor
upgrade: none
refs: artyomsv/scrivener#146, artyomsv/scrivener#148
---
- `docker compose up` now also starts `web`, `vault-service` and Keycloak, only for this computer.
- `deploy/local/create-user.sh` makes a login and shows its random password once.
- The log of Keycloak names no user, also not after a refused password.
