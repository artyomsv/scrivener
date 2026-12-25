---
upgrade: none
refs: artyomsv/scrivener#168
---
- The first browser tests run against the whole local stack in each pull request: the start page in
  both languages and the login form of Keycloak. `deploy/local/compose.e2e.yml` is the small overlay
  for them.
