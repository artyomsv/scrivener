---
headline: The service lists uploads and documents
upgrade: none
refs: artyomsv/scrivener#270
---
- `GET /api/uploads` gives the uploads that are not read yet, and `POST /api/documents/query` gives the
  documents. Both have pages with the newest upload first. Filters and other orders come later.
- `GET /api/uploads/{uploadId}` and `GET /api/documents/{documentId}` give one of them. The first
  time that a session opens a document, the access log gets the line `DOCUMENT_OPENED`.
- A record that does not open any more has a mark and hides no other one. The log then has the new
  event `record_content_damaged` with the type and the number of such records.
