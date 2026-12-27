---
headline: A record that somebody moves in the database does not open
upgrade: format
refs: artyomsv/scrivener#1159
---
- A document, a return and a frozen copy name the row above them inside of their lock: the upload,
  the year or the return. If somebody with access to the database moves such a record to another row,
  it does not open. The values of a document had this already.
- The log then has the new event `record_moved` with the type of the record. No alarm looks at this
  event yet, so an operator must search the log for it. The app itself never moves a record.
- Documents, returns and frozen copies of an earlier build do not open any more. No real document was
  stored before this change. A local test database must be made new.
