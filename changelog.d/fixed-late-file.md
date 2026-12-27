---
headline: A deleted upload leaves no file behind when its write failed shortly before
upgrade: none
refs: artyomsv/scrivener#1100
---
- The storage can finish a file up to 30 minutes after the write failed. The deletion now waits for it. Nobody
  could open such a file, because it has no key.
