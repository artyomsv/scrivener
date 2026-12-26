---
refs: artyomsv/scrivener#267
---
- The content of an upload is checked, hashed and locked while it comes in. Its first bytes must be those
  of a PDF, JPEG or PNG, and its size must be the announced one. No path uses this yet.
- The data key of a stored file is also overwritten when the transaction that opened it fails.
