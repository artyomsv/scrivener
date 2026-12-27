---
headline: The service takes the content of a file
upgrade: none
refs: artyomsv/scrivener#268
---
- `PUT /api/uploads/{uploadId}/content` checks the size and the type, locks the file while it comes, and
  stores it with one document. A file that does not fit into the vault any more is refused at its end.
