---
upgrade: none
refs: artyomsv/scrivener#100, artyomsv/scrivener#132
---
- `ci/private-mode-check.sh` shows that each required check has its script in this repository, and
  `ci/merge-check.sh` reads the gates of one commit. A run of a fork is never a proof.
- `watch.yml` looks each day at the scheduled workflows, the cache and the end dates of exceptions, and
  writes a fault into one issue.
