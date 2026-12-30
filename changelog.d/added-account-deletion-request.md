---
headline: A person can ask for the deletion of the account and cancel it
upgrade: none
refs: artyomsv/scrivener#312
---
- `POST /api/account/deletion` closes the account and ends all vault sessions. With a fresh check of the
  vault code or recovery key the deletion does not wait. With only a fresh login it waits 7 days, and
  `DELETE /api/account/deletion` cancels it.
- The feature flag `account-deletion` is off by default, because the steps that delete the data do not
  exist yet.
