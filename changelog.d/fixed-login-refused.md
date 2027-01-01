---
headline: A login with the right password and code no longer ends without a login
upgrade: none
refs: artyomsv/scrivener#1475
---
- Before, this happened rarely: the login service closed a waiting connection in the same moment, and
  the person was back on the first page and had to log in again. Now each request to the login
  service has its own connection.
- For the same reason, the app could say for some seconds that the login service does not answer.
- If an answer of the login service is lost all the same, the page says so and has "Try again".
- The log of the service now has the line `login_refused` with the reason.
