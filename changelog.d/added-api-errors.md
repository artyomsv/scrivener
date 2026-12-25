---
headline: Each error of the API has one form with a fixed code and a request ID
upgrade: none
refs: artyomsv/scrivener#181, artyomsv/scrivener#186
---
- An error never repeats a name, a value or a message. The log has the same request ID.
- The service refuses unknown and double fields, unknown query parameters and a JSON body over 1 MiB.
