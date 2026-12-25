---
headline: The Helm chart opens only the needed network paths and can start its own test services
upgrade: config
refs: artyomsv/scrivener#382
---
- Name in `ingress` who may reach the app from outside, in `login.url` the realm of Keycloak, and in
  `secrets.loginClient` and `secrets.loginCa` the two Secrets for it. The chart does not start without them.
- A database or a Keycloak outside the cluster needs `addressRanges`. No other address outside the cluster
  is open for the service.
- `bundled.enabled` starts PostgreSQL, SeaweedFS and Keycloak for a test cluster. Nobody saves their data.
