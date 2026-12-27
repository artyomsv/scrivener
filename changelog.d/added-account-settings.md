---
headline: The service shows and changes the settings of the account
upgrade: none
refs: artyomsv/scrivener#303
---
- `GET` and `PATCH /api/account` give and change the language and the monthly limit of the AI cost. They
  work with a locked vault. The operator sets the maximum with `docvault.ai.month-limit` in CHF.
