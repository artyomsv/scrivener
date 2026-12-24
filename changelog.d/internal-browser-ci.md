---
upgrade: none
refs: artyomsv/scrivener#167, artyomsv/scrivener#171
---
- The browser tests trust the local CA and no longer ignore a certificate fault.
- A new or changed browser test runs 10 times in its pull request. An unstable one can go into
  quarantine for max 7 days, and never when it tests isolation, keys, lock or consent.
