---
upgrade: config
refs: artyomsv/scrivener#135
---
- The image `web` forwards `/api` to the service and checks its certificate. Uploads and downloads
  go through in small parts and never reach a file. The largest upload is 50,000,000 bytes.
- The image needs two more names, `DOCVAULT_PUBLIC_HOST_PORT` and `DOCVAULT_UPSTREAM`, and the CA of
  the service in `/run/tls/ca.crt`.
