---
headline: A daily job loads and checks the virus signatures for the scan of uploads
upgrade: none
refs: artyomsv/scrivener#375
---
- The job `signatures` of the local stack starts only with the profile `sandbox`. It keeps the old
  signatures when a load fails, and its log says when they get old. Nothing uses them yet.
