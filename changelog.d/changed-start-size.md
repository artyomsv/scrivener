---
headline: The first page of the app loads less
upgrade: none
refs: artyomsv/scrivener#1394
---
- The navigation, the menu of the vault and the warning before the lock now come in a file of their own. The app
  loads it before it shows the first page of a person who is logged in, so "Lock now" and the warning also work
  when the network goes away after that. If this file does not come, the app says so and offers "Load again" and
  "Lock now".
