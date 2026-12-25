---
upgrade: migration
refs: artyomsv/scrivener#221
---
- Run the image once with the command `migrate` before the start of this version. It adds the table
  `vault.idempotency_key`. The version before still works after it.
- A request that creates a record will need the header `Idempotency-Key`. The same request again gives the
  same record, and the same key with another content is refused. No path creates a record yet.
- The service deletes the keys after 24 hours by itself.
