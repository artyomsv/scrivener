---
headline: A repeated request for a new recovery key works also when its label is damaged
upgrade: none
refs: artyomsv/scrivener#234
---
- When the answer to "make a recovery key" was lost, the browser sends the request again. With a damaged
  label it got a fault. Now it gets the key with the note that its label is damaged.
