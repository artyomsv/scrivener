---
headline: An upload gets its answer when the storage stops in the middle
upgrade: none
refs: artyomsv/scrivener#1419
---
- Before, such an upload could wait for up to 30 minutes and keep one of the 50 connections to the storage. Now the app ends it when the storage takes nothing for 30 seconds. A slow line of the user does not count.
