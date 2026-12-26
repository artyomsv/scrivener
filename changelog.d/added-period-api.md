---
headline: The service lists, reads and creates the years of a vault
upgrade: none
refs: artyomsv/scrivener#540
---
- A vault has each year once, also when two requests come at the same time. The service locks the year
  with the key of the vault, so no log line, no address and no table shows it.
