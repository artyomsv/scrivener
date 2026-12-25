---
headline: The local stack starts the app and its login with a second factor
upgrade: config
refs: artyomsv/scrivener#146, artyomsv/scrivener#148
---
- `docker compose up` now also starts `web`, `vault-service` and Keycloak, only for this computer.
- `deploy/local/create-user.sh` makes a login and shows its random password once.
- The log of Keycloak names no user, also not after a refused password.
- Run `deploy/local/init.sh` and `ci/build.sh` again before the next start. The new services read the
  secrets `keycloak_admin`, `oidc_web`, `oidc_runner` and `oidc_accounts` and their certificates.
