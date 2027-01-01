---
headline: A second tab does not lock all tabs any more just after a new unlock
upgrade: none
refs: artyomsv/scrivener#1117
---

- One unlock opens the vault in all tabs. A second tab could still get an answer for the session before it, and then it locked every tab, with the text that a person was typing. Now this tab empties itself, asks once more, and opens again when the vault is open. Only the input of this second tab is lost.
- When another person has logged in since then, all tabs lock at once, and none opens again by itself.
- A real lock still empties all tabs in less than 1 second. "Lock now" and a logout do so without any wait.
