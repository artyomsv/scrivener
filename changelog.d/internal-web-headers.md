---
upgrade: none
refs: artyomsv/scrivener#134
---
- The image `web` serves the start page on port 8443 with TLS and sends the strict security headers
  with every answer, also with error pages. Another host name gets 421.
- The image needs `DOCVAULT_PUBLIC_HOST` and the files `tls.crt` and `tls.key` in `/run/tls`.
