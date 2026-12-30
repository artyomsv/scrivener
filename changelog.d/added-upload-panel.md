---
headline: The documents page has a panel that uploads files
upgrade: none
refs: artyomsv/scrivener#275
---
- The page checks number, size and first bytes of the files before it sends them. Each refused file keeps
  one reason and does not stop the others.
- Max 3 files are sent at the same time. A lock stops them, and they go on after the unlock.
- The list of the documents is not there yet.
