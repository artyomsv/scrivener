---
headline: A change in the database at the wrong moment can no longer become a valid unlock method
upgrade: none
refs: artyomsv/scrivener#236
---
- The service checks the list of unlock methods and then writes a new check value. Before, a person who can write to the database could change the list between these two steps, and the service then confirmed the change. Now it confirms only the list that it has checked, and the next use of the list finds the change.
