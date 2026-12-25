---
refs: artyomsv/scrivener#428
---
- `GET /api/ai/providers` gives a logged-in user the AI providers that are on and passed the checks:
  name, model group, country, retention class, version of the consent text and which one is the
  default. It has no price and no address. Without a provider the list is empty.
