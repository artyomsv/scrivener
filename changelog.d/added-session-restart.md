---
headline: After a restart of the service, an open vault works again without a new unlock
upgrade: none
refs: artyomsv/scrivener#244
---
- The next request with the vault cookie opens the vault again. Both end times of the session stay as they were.
- The service tests the list of unlock methods and the content of the vault first. If a test fails, the
  session ends, and the person must unlock again. A changed list or a
  changed session row also writes `SECURITY_ALARM`.
- After a crash of PostgreSQL all sessions are gone, and each person unlocks again. No data is lost.
