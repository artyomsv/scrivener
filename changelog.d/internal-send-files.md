---
upgrade: none
refs: artyomsv/scrivener#274
---
- The app can send files with progress, three at the same time. No page uses it yet.
- A lock stops all files. After the unlock they go on, as long as the page was not loaded again
  and it is still the same login. The page asks for the login again when its last answer is 5 seconds old.
