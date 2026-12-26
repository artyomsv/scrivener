---
headline: Old stored files and old entries of the delete list go away each day
upgrade: none
refs: artyomsv/scrivener#330
---
- The service deletes marked files when their time is over, uploads that never ended after 1 hour, and files of
  the delete list after 40 days. It works at its start and then once a day.
- The start stops with `upload_limit_not_valid` when `docvault.upload.unfinished` is shorter than 1 hour. The
  default is 1 hour, so nothing changes without an own value.
- The log has the events `object_purge_ended` and `object_purge_failed`, with a number and a code.
