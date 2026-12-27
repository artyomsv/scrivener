---
headline: The log says when the service could not mark a failed upload
upgrade: none
refs: artyomsv/scrivener#1175
---

- The new line is `object_give_up_failed`, with the level WARN. One line needs nothing: the service deletes the file
  later by itself. Many lines mean a fault of the database.
