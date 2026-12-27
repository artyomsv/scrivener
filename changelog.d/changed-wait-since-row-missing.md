---
headline: A stored file without a row now waits 7 days from the day when its row is missing
upgrade: migration
refs: artyomsv/scrivener#331
---
- Before, only the age of the file counted. An old file that lost its row by a fault could go in the next round.
  This deletion is still behind the flag `delete-object-garbage`, which is off.
- `release-garbage` refuses a number that is higher than the one of the last count.
- The two log lines of the count have the new number `leftOut`.
