---
headline: A tab that still loads shows the unlock page after a lock
upgrade: none
refs: artyomsv/scrivener#254
---

- A lock in another tab could come while a tab still loaded. This tab then said "This page cannot be shown." and not the unlock page.
- When another device locked the vault, the page "Keys" could say "Loading" for ever.
- An error in one step of the lock could leave data in the memory of the tab, and the other tabs did not hear of the lock. Now all other steps still run.
