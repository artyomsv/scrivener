---
headline: The access log shows each download of an original file
upgrade: none
refs: artyomsv/scrivener#1348, artyomsv/scrivener#273
---
- A download of the original of a document writes the line `DOCUMENT_OPENED`, once for each document
  and each unlock of the vault. Before, it wrote no line, so nobody could see it on the page Activity.
- When the line cannot be written, the download gives nothing.
