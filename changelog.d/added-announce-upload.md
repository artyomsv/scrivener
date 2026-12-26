---
headline: The service takes the announcement of a file
upgrade: none
refs: artyomsv/scrivener#266
---
- `POST /api/uploads` checks type, size and the limits of the vault, and stores the locked name. The
  content cannot be sent yet. An announced file without content is planned for deletion after 1 hour.
