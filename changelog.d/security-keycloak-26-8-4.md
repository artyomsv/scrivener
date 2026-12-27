---
headline: Keycloak 26.8.4 repairs the known faults of the login service
upgrade: config
refs: artyomsv/scrivener#1311
---
- **Make a backup of both databases first.** At its first start, the new Keycloak changes its database. The only way
  back is a restore.
- A realm that exists needs one new setting: the scope `kc-admin-api` for `docvault-accounts`. Without it, the app
  cannot delete a login. `docs/runbooks/R10-update.md` has the command and the way in the admin console. A new realm
  has it from the realm file.
- **If you have own clients for the admin API:** Keycloak now ignores a role that is only in the token, for example from
  a mapper. Give the role to the account of the client. The client also needs the scope `kc-admin-api`.
- All logins stay: the same names, passwords and second factors.
- With the old version, nobody could take over a login through the fault CVE-2026-18963 with our settings: "Forgot
  password" is off.
