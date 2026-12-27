---
headline: The login pages have the language that is chosen in the app
upgrade: none
refs: artyomsv/scrivener#1079
---
- Before, the language of the browser decided. The app now names its language with `ui_locales`, which permits only
  `de` and `en`. Each other query of the login path is still refused.
