---
upgrade: none
refs: artyomsv/scrivener#189, artyomsv/scrivener#191, artyomsv/scrivener#193
---
- The web app has one way to call the server. It sets the headers against forged requests, drops late
  answers of a locked vault and gives each error a code.
- Data of an open vault has its own keys in memory, so that a lock can drop it.
- The screens X1 to X6 and three error boundaries are there. No text of an error reaches the page or
  the console.
