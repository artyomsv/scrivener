---
upgrade: none
refs: artyomsv/scrivener#175
---
- `ci/find-candidate.sh` finds the tested images that belong to a commit on `master`. A release with
  only a new changelog so uses the images of the commit before it. A run of a fork, a cancelled run or
  a changed file is refused with a fixed code.
