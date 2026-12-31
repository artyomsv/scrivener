---
headline: A slow download no longer fills the memory of the service
upgrade: none
refs: artyomsv/scrivener#1372
---
- When a browser took an original slowly, the service could read the whole file into its memory. Some
  such downloads at the same time could take several hundred MB.
