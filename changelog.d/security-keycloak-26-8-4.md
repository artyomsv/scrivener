---
headline: Keycloak 26.8.4 repairs the known faults of the login service
upgrade: config
refs: artyomsv/scrivener#1311
---
- **Make a backup of both databases first.** At its first start, the new Keycloak changes its database. An older
  Keycloak cannot use it after that, so the only way back is a restore.
- A realm that exists needs one new setting. In the admin console, realm `docvault`: Clients > `docvault-accounts` >
  Client scopes > Add client scope: `kc-admin-api`, as "Default". Without it, the app cannot delete a login. A new
  realm has it from the realm file.
- With the old version, nobody could take over a login through the fault CVE-2026-18963 with our settings: "Forgot
  password" is off.
