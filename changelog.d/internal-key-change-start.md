---
refs: artyomsv/scrivener#289
---
- The first step of a key change for an open vault exists, behind the flag `key-change`. A new vault code or recovery key takes the place of the old one, and the vault gets a new key in the same moment. The records get the new key in a later step, which does not exist yet.
- The vault opens only together with the old key, as long as a key change runs.
- A name or a year whose key is gone has `oldKeyMissing`. Nobody can write over it.
