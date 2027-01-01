---
headline: A large request that is refused shows its reason, and no longer an error of the web server
upgrade: none
refs: artyomsv/scrivener#1143
---
- This is about a request from another site and about a body over its limit. The service ended the connection
  together with its answer. When a large body was still on its way, the answer could be lost, and the web
  server answered 502. Now the service stops to read, and ends the connection 2 seconds later. At most 200
  connections wait for this at the same time.
