---
headline: The service starts, answers its health checks and writes a log without content
upgrade: config
refs: artyomsv/scrivener#110, artyomsv/scrivener#116
---
- Set `DOCVAULT_TLS_CERTIFICATE` and `DOCVAULT_TLS_KEY` to the paths of the certificate and the
  private key, both as PEM files. Without them the service does not start.
- The health checks are on port 9000 with TLS. Do not open this port to the public.
