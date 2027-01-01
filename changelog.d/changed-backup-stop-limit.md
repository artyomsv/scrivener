---
headline: The backup job stops only when more than 20% and more than 10 stored files are gone
upgrade: none
refs: artyomsv/scrivener#1434
---
- Before, one deleted file of only a few stopped the job with `too_many_gone` each day. Then no old dump was deleted either. Now up to 10 stored files that are gone in one run never stop it. They move to `removed/<date>/` and stay there for the normal time.
- With more than 10, the job stops as before when they are more than 20% of its copy. Runbook R02 says what to look at.
- Look at once: the stop can end by itself. When new files make the part that is gone 20% or less, or when 10 or fewer are still gone, the next run ends well and moves them.
- So a copy with 10 stored files or fewer can lose all of them in one run without an alarm. Look at the line `objects <n> gone <m>` of the runs from time to time.
- The privacy page says the same in both languages.
