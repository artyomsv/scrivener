---
headline: A login counts as deleted only after a better proof
upgrade: config
refs: artyomsv/scrivener#315
---
- **Look at `docvault.login.url` before the update.** It must be an `https` address that ends with `/realms/<name>`,
  without a slash after it. Else the service does not start (`login_address_not_valid`).
- The service asks Keycloak with another test request if it may delete this user. A proxy that blocks only the method
  `DELETE`, and a permission that protects one user, no longer make a login "gone" that is still there.
- Once a day the service looks if its client has the scope `kc-admin-api`. The log says `accounts_scope_missing` when it
  has not, and `accounts_scope_not_checked` when Keycloak gave no token. The service starts all the same.
  `docs/runbooks/R10-update.md` has the repair.
- Nothing of this runs yet: the deletion of an account is still off.
