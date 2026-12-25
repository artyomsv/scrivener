---
headline: A person can log in with Keycloak and log out again
upgrade: config
refs: artyomsv/scrivener#182
---
- `https://<app>/api/auth/login` asks for the password and the code of the second factor, then the browser is back on the start page. `/api/auth/logout` ends the login in the app and at Keycloak.
- An operator sets three new values without a default: `docvault.login.url` (address of the realm), `docvault.login.ca` (file with the CA of Keycloak) and `docvault.login.secret-file` (file with the secret of the client `docvault-web`, 32 or more characters). The local stack has them already.
- In the Helm chart these are `login.url`, and the names of two Secrets: `secrets.loginCa` (key `ca.crt`) and `secrets.loginClient` (key `secret`).
