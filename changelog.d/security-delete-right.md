---
headline: The client that deletes logins can no longer read users or give roles
upgrade: none
refs: artyomsv/scrivener#149
---
- The client `docvault-accounts` in Keycloak has one permission in place of the role `manage-users`.
- Keycloak reads the realm template only once. In a stack that already runs, the client keeps the old
  role until its Keycloak database is made new.
