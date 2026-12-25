---
headline: One user can no longer slow down the service for the others
upgrade: none
refs: artyomsv/scrivener#203
---
- A user may send 20 requests per second, with a short peak of 60. More requests get 429 `too_many_requests` with `Retry-After`. The key `docvault.web.max-rate` changes the rate.
