---
headline: The service refuses a file for the vault of another login
upgrade: none
refs: artyomsv/scrivener#1294
---
- All tabs of a browser have one login. When another person logged in and unlocked in a second tab at the
  wrong moment, a file that waited in the first tab could go into the vault of this person. Now the page
  says with each file for which login it is, and the service refuses it for each other one. The page then
  drops all files that wait and says so.
- A page that was open during the update does not say this yet, so the service refuses each new file of
  it. The file stays in the list as "Not sent" with the general text for a fault, which also names the
  operator. The operator is not needed here, and nothing of the file is stored. Load the page again and
  choose the files again.
