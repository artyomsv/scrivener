---
headline: The box that reads documents has no shell and no package manager any more
upgrade: none
refs: artyomsv/scrivener#364
---
- The image `docproc` holds only Python, its packages and the libraries that they need. So a hostile file finds fewer programs to misuse.
- It has no public certificates: it trusts only its gateway.
- Each library keeps its package name and its licence text, so the scan for known faults still sees it.
