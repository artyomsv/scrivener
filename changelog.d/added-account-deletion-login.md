---
headline: The deletion of an account also deletes the login and then ends
upgrade: none
refs: artyomsv/scrivener#315
---
- After the files and the rows, the deletion of an account deletes the login in Keycloak and the user
  row. Then the lines of the access log name no person any more. Without an entry in the delete list, the
  login stays.
- The entry of an account in the delete list now always holds the user ID of Keycloak. So it can also find
  an account in a backup that is older than the vault.
- A browser that is still logged in is logged out. It cannot make a new account with its old login. So the
  task of the deletion stays for 10 more minutes.
- While Keycloak is away, the deletion waits and tries again each minute. The new log line
  `account_login_not_deleted` says why.
- The feature flag `account-deletion` stays off, because no page can cancel a planned deletion yet.
