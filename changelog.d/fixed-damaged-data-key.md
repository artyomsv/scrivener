---
upgrade: none
refs: artyomsv/scrivener#234
headline: A broken label of a key no longer stops the vault page
---
- An unlock method whose data key does not open no longer stops `GET /api/vault`, a new label or a new
  recovery key. It has `contentDamaged`, as for the other damaged labels.
- The repair of a damaged recovery key takes the highest number so far, and not always 1.
