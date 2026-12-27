---
headline: A refused upload shows its reason, and no longer an error of the web server by chance
upgrade: none
refs: artyomsv/scrivener#1143
---
- The service ended the connection together with its answer. When a large body was still on its way, the
  answer could be lost, and the web server answered 502. Now the service stops to read, and ends the
  connection 2 seconds later.
