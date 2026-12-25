---
headline: A job deletes lines of the access log that are older than 12 months
upgrade: none
refs: artyomsv/scrivener#301
---
- Start the job `log-clean` of the local stack once a day. It says how many lines it deleted.
  `deploy/local/README.md` has the command.
