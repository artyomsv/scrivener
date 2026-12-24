---
headline: The service refuses to start when secrets could reach a disk
upgrade: config
refs: artyomsv/scrivener#144
---
- Start the container with a read-only root, `/tmp` in memory, no swap (the limit for memory and swap is the
  same as the one for memory) and the core dump limit 1. The Compose file has a block with these settings.
- If something is missing, the log has one of the codes `disk_writable`, `swap_active` or `core_dump_active`.
