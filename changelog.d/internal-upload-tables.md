---
upgrade: migration, format
refs: artyomsv/scrivener#264, artyomsv/scrivener#415
---
- Run the image once with the command `migrate` before the start of this version. It adds the tables
  `vault.upload`, `vault.document` and `vault.index_snapshot`. These three do not stop the version before.
- The content of a document and the list of the saved index files have their first format version. The names,
  the types and the reading states are only in locked content. Nothing writes these tables yet.
