---
headline: The page Settings, Account exists. Today it says that the app cannot delete an account yet
upgrade: none
refs: artyomsv/scrivener#317
---
- With the feature flag `account-deletion` on, the page shows what is deleted, what stays and for how
  long. A person with a key confirms with it, and the account goes at once. A person without a key logs in
  again, and can cancel for 7 days on the same page.
- The flag stays off, and no finished program starts with it: nobody has tried a whole restore with a
  deleted account yet (artyomsv/scrivener#324).
- After a deletion, the welcome page also says "Your account is deleted." when the login service is away,
  and no more that the documents are not affected.
- When the answer to a deletion is lost and the login then ends, the welcome page says that the account is
  possibly deleted, and how to find out.
- While an account is being deleted, the frame says no more that the vault code opens the vault.
