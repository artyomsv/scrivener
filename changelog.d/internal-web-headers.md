---
upgrade: none
refs: artyomsv/scrivener#134, artyomsv/scrivener#155
---
- The image `web` serves the start page on port 8443 with TLS and sends the strict security headers
  with every answer, also with error pages. Another host name gets 421.
- The image needs `DOCVAULT_PUBLIC_HOST` and the files `tls.crt` and `tls.key` in `/run/tls`.
- The build of the UI refuses a source map, a file without a hash in its name and a chunk over its size
  budget.
