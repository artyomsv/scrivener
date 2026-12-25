---
upgrade: none
refs: artyomsv/scrivener#147
---
- The realm template of Keycloak: three clients, the roles, the times of a login, and a login that
  always wants a password and a one-time code.
- The image `ops-tools` fills the template with the address of the app and the client secrets.
- CI loads the template into Keycloak 26.7.0 and tries what must not work: a login without the second
  factor, without PKCE or back to another address, and the password grant.
