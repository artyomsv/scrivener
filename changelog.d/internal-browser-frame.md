---
upgrade: none
refs: artyomsv/scrivener#165, artyomsv/scrivener#166
---
- Each browser test finds violations of the content security policy, console output and requests to
  another origin. Pages with planted faults prove it in CI.
- Reports of browser tests are checked before their upload: file types, size, secrets and foreign
  addresses.
