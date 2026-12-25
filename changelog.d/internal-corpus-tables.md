---
upgrade: migration
refs: artyomsv/scrivener#487
---
- Run the image once with the command `migrate` before the start of this version. It adds the four tables of the
  schema `corpus` for the official sources. The version before still works after it.
- The database refuses a second approved version for the same source and first year, and an approved version
  without its file, text or signature.
