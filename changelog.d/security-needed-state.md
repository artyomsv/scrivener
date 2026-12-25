---
headline: Each address of the service checks login, role and account in one place
upgrade: none
refs: artyomsv/scrivener#185
---
- A person without the needed role gets 403 `role_missing`, and an account that is being deleted gets 409 `account_closing`. The check comes before the service looks at the content of a request.
