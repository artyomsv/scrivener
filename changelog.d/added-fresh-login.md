---
headline: The service can ask a person to log in again before an important action
upgrade: none
refs: artyomsv/scrivener#298
---
- `GET /api/auth/login?prompt=login` ends a login that is older than `docvault.checks.fresh-login` (5 minutes) and
  asks Keycloak for the password and the second factor. Another site cannot start this.
- The deletion of an account will use this rule. No page uses it yet.
