---
headline: The service deletes a document or an upload
upgrade: none
refs: artyomsv/scrivener#273
---
- `DELETE /api/documents/{documentId}` and `DELETE /api/uploads/{uploadId}` take the keys and the rows
  at once, so nobody can open the content any more. The files follow within a moment.
- The request says what the person saw. When something changed since then, nothing is deleted.
- The pages for it come later.
