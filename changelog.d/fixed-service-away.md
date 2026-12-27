---
headline: After a restart of the service, the web server finds it again within 3 seconds
upgrade: none
refs: artyomsv/scrivener#1078
---
- Before, some requests could fail for up to 10 seconds more. The web server kept a wrong address.
