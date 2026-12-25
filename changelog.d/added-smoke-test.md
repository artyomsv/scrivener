---
headline: A smoke test says if an update works, without a login
upgrade: none
refs: artyomsv/scrivener#170
---
- `deploy/smoke.sh <app address> <login address> <version>` waits for the new version. Then it checks the
  pages, their headers, the closed paths, the login page and the certificates in less than 30 seconds.
- Each kind of fault has its own exit code. The output holds no address and no part of an answer.
