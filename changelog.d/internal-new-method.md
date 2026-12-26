---
upgrade: none
refs: artyomsv/scrivener#231
---
- `POST /api/vault/methods` stores a new vault code or recovery key during the set-up. The code and the key
  never leave the browser: the request names only the kind and the method that the new one replaces. The new
  method has no key yet and opens nothing. In an active vault the call is refused with
  `fresh_check_required`.
