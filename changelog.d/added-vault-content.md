---
upgrade: none
refs: artyomsv/scrivener#235
headline: The vault can have a name and the persons of the household
---
- `PATCH /api/vault` changes the name, the canton and the persons of the open vault, max 20 persons. All of
  it is locked with the vault key. The page for it comes later.
- `GET /api/vault` shows them only while the vault is open.
- A change with an old version is refused, and nothing is overwritten.
- Broken bytes of the name do not stop the page of the vault, and the user can write the name again.
