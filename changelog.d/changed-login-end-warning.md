---
headline: Near the end of your login, each tab says that a new unlock gives no more time
upgrade: none
refs: artyomsv/scrivener#1390
---

- The warning also says it after the page was loaded again. Before, it offered an unlock that could not help.
- Typed input is no longer lost when the old session ends just after a new unlock. The page waits 5 seconds at the longest for the times of the new session.
- `GET /api/me` has the new field `loginEndsAt`.
