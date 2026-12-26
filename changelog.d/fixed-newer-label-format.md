---
upgrade: none
refs: artyomsv/scrivener#234
headline: An older build no longer writes over the label of a key from a newer build
---
- A label or key number in an unknown format looked damaged. So the user could write it again, and the
  old one was lost. Now the answer is `internal_error`, and nothing changes.
