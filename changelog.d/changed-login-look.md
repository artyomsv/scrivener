---
headline: The login pages have the look, the simple words and the name of the app
upgrade: none
refs: artyomsv/scrivener#1079
---
- `keycloak-realm.sh` takes the name from `DOCVAULT_BRAND_NAME`. Set it to the same name as for `vault-service`. Without
  it the login works, and its pages show "App".
- The look comes from the realm file, which Keycloak reads only when it makes the realm. A realm that exists keeps its
  old look and works as before. Part 09, section 11.3 says how to switch the new look on.
- The chart refuses a `brand.name` that Keycloak could not show: more than 60 letters, or one of `" \ < > & { } $ @`.
