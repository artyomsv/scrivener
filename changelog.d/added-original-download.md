---
headline: The unchanged original file of a document can be downloaded
upgrade: none
refs: artyomsv/scrivener#272
---
- `GET /api/documents/{documentId}/content` sends the original bytes as a download without a file
  name. The page has no button for it yet.
- A file that somebody changed in the storage is never shown as complete. It gives the security
  alarm `object_changed`.
