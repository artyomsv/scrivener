---
upgrade: format
---
- Locked records of an upload, a vault and an unlock method have their first format, version 1. There
  is no older record, so an operator does nothing.
- `vault-crypto` calculates the check value of the method list and hides the exact size of a content.
- Two rules in `arch` keep keys out of texts and Tink inside of `vault-crypto`.
