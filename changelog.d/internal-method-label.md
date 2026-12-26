---
upgrade: none
refs: artyomsv/scrivener#234
---
- `PATCH /api/vault/methods/{methodId}` changes the label of an unlock method. The label is locked with an
  own data key. `GET /api/vault` sends it, and the number of a recovery key, only while the vault is open.
- A damaged label does not stop `GET /api/vault`. The method has `contentDamaged` then, and a new label repairs it.
- A recovery key gets its number when it is made, also without a label.
