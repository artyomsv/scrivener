---
refs: artyomsv/scrivener#274
---
- `GET /api/me` has the new field `loginMark`. It names no person. A renewal of the token and a fresh
  login keep it, another login or another person has another one. So a page can see that somebody else has
  logged in. No page reads it yet.
