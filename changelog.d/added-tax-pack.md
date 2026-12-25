---
headline: The app holds its first pack, and an operator must enable it
upgrade: config
refs: artyomsv/scrivener#532
---
- Set `DOCVAULT_PACKS_ENABLED=ch-zh-tax` before the update. Without it the service does not start (`pack_not_valid`).
- The pack "Swiss tax, Zurich" knows its years: 2026 with a return, 2000 to 2025 and later years as an archive.
  Its document types, checklist and calculations come later.
