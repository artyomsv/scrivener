---
headline: A broken part of an export never looks like a whole download
upgrade: none
refs: artyomsv/scrivener#309
---
- After a fault in the middle of a part, the connection is closed before the end of the answer is written.
  Before, a slow browser could take half a part for a whole one. Only with the feature flag `export`.
