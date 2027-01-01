---
headline: The deletion of an account deletes all files and all data of the user
upgrade: none
refs: artyomsv/scrivener#314
---
- After the keys and the entry in the delete list, the deletion of an account deletes each file with all
  its versions. Then the vault and all other rows of the user go. A file whose upload still runs goes when
  its time is over, and the rows wait for it.
- The user row, the login and the lines of the access log stay. The lines name no person.
- The feature flag `account-deletion` stays off, because the step that deletes the login does not exist
  yet.
