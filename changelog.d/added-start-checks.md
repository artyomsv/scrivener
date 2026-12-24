---
headline: The service checks its database, address and Java options before it starts
upgrade: config, migration
refs: artyomsv/scrivener#142, artyomsv/scrivener#143
---
- Set `DOCVAULT_PUBLIC_ORIGIN` to the address that users open, for example `https://app.localhost:8443`, and
  `QUARKUS_HTTP_PROXY_TRUSTED_PROXIES` to the address or name of the proxy.
- Set `DOCVAULT_DB_APP_URL`, `DOCVAULT_DB_APP_CA` and `DOCVAULT_DB_APP_PASSWORD_FILE`, and the same three with
  `DOCVAULT_DB_WORKER_`.
- The first migration has changed. Make a database from an earlier test build new, then run `migrate`.
- A fault stops the start with one code in the log. The codes are in part 09, section 13.
