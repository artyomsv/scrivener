---
headline: A script makes a restored database safe before the first start
upgrade: none
refs: artyomsv/scrivener#326
---
- `deploy/ops/after-restore.sql` ends all consents, empties old answers, sets interrupted jobs back and
  sets the AI cost of the month. A person gives it the bill of the AI provider in CHF.
