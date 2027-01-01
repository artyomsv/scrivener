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
- The login service now stores the number of wrong passwords and codes of a person, with the time and the network
  address, for max about 12 hours. The cookie that stays after a logout has mostly a new random ID, and only in
  rare cases still the ID of the ended login. The privacy page says both. It also names a second, encrypted cookie that
  can stay. Both open nothing.
- All logins stay: the same names, passwords and second factors.
- With the old version, nobody could take over a login through the fault CVE-2026-18963 with our settings: "Forgot
  password" is off.
