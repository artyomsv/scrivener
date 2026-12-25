---
headline: Only one instance of the service works at a time, a second one waits
upgrade: none
refs: artyomsv/scrivener#145
---
- The ready path says no while another instance works, or while the database gives no answer.
- The service needs a direct connection to PostgreSQL. A proxy that shares connections breaks the lock.
