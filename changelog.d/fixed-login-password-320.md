---
headline: The password page of the login no longer scrolls to the side on a 320 px phone in Safari
upgrade: none
refs: artyomsv/scrivener#1280
---
- In WebKit the password field did not get narrower than 234 px, so the button "Show password" ended
  1 px outside a window of 320 px. Measured in the WebKit of the tests, not on a real iPhone.
