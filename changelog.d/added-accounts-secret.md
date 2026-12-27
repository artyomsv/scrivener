---
headline: The service gets the secret with which it will delete a login
upgrade: config
refs: artyomsv/scrivener#315
---
- An operator sets one new value without a default: `docvault.accounts.secret-file`, the file with the secret of the client `docvault-accounts` (32 or more characters). It is the same secret as in the realm of Keycloak. The local stack has it already.
- In the Helm chart it is `secrets.accountsClient`, the name of a Secret with the key `secret`.
- `docvault.login.url` must be an `https` address that ends with `/realms/<name>`, without a slash after it. Else the service does not start (`login_address_not_valid`).
- Without a good secret the service does not start (`accounts_secret_not_valid`). No login is deleted yet: the step of the account deletion that does it comes later.
