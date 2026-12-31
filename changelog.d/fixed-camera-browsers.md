---
headline: The Tab key passes the camera picture in one press, and no file loads twice
upgrade: none
refs: artyomsv/scrivener#1354
---
- In the Firefox of the tests the picture of the camera took two presses of the Tab key, and the
  second one showed no focus ring. The picture is no stop of the Tab key any more.
- In the WebKit of the tests a press of "Scan the code" loaded the start file of the app a second
  time, about 190 kB. It loads once now.
- Both were measured only in the test browsers on Linux, not in Firefox or Safari on a real device.
