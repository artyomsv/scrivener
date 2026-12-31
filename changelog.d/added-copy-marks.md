---
headline: A deleted document hands its place to one of its copies
upgrade: none
refs: artyomsv/scrivener#273
---
- Before a document goes, the marks of its copies move to the paper that counts next. No code writes
  such a mark yet, so no user can notice it today.
- A record of the vault that does not open does not stop the deletion. The log then has the new
  event `document_marks_not_read` with the number of such records. An operator does nothing for it.
- A document that does not open keeps its mark. A copy whose upload does not open can not take the
  place of the deleted paper, and its mark moves like the others.
