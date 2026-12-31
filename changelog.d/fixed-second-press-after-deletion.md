---
headline: A fast double click on "Delete document" no longer reaches the page behind the dialog
upgrade: none
refs: artyomsv/scrivener#1280
---

- When the answer came between the two presses, the second one went to the page: the keyboard and a screen
  reader lost their place at the heading of the list. The dialog now stays for half a second after the press.
- The list of the documents measures only its width. Before, WebKit wrote an error to the console when the list
  became cards behind an open dialog.
