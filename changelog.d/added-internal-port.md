---
headline: The service has a second port for the runner of the jobs
upgrade: none
refs: artyomsv/scrivener#343
---
- Port 8444 is only for the runner and the gateways of the jobs. It uses TLS with the certificate of the service, and it refuses each caller until the job functions exist.
- Do not make this port public. The app needs no way to it from outside.
