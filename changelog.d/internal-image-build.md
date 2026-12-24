---
upgrade: none
refs: artyomsv/scrivener#125, artyomsv/scrivener#126
---
- `ci/build.sh` builds all Java and UI outputs once and then the images `vault-service` and `web`,
  which only copy them. Nothing is pushed.
- The images run without root rights and with a read-only root. CI starts both.
