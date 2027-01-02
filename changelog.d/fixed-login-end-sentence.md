---
headline: After a logout in another tab, the old tab always says that the login ended
upgrade: none
refs: artyomsv/scrivener#1569, artyomsv/scrivener#317
---
- Before, the old tab sometimes came to the welcome page without a word, and data that needs only the login
  stayed in its memory. It depended on which of two signs of the logout came first.
- On the page of the account, only with the feature flag `account-deletion`: nobody reads about the account
  of another person, also not a person who logs in later in the same browser. After a lost answer, a poll says
  how a cancel ended, and "possibly deleted" has an end. When the connection is gone before the request, the
  page says that nothing was sent.
