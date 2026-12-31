---
headline: A document can get a new name
upgrade: none
refs: artyomsv/scrivener#271
---
- `PATCH /api/documents/{documentId}` changes the name of a document. A change with an old version is
  refused. Type, year, person and issuer come later.
