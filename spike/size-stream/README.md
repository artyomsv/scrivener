# Spike 2: index size and the 50 MB stream

Code for a measurement. It is never merged. The numbers are in the pull request.

| Folder | Ticket | Question |
|---|---|---|
| `index` | E02-14 | Memory, size and opening time of the search index with 2,500 and 25,000 pages |
| `stream` | E02-15 | 50,000,000 bytes through nginx and Quarkus in both directions: is a file written, and how much memory is used? |

Everything runs in `.github/workflows/spike-size-stream.yml`.

## The pages of `index`

- No real text and no person. Each page is a row of random German words with about 2,000 characters and `TEST-` numbers.
- Rank 1 to 12,528: the words of the German Debian handbook, the most used word first. After them: the other words of the Ubuntu package `wngerman`. Together 361,019 words. Both packages are loaded in the run and are not copied into this repository.
- A word at rank r is drawn with the weight 1 / (r + 2.7)^s. `s = 1.3` gives as many different words as the handbook after 110,229 words. `s = 1.0` gives three times as many and is the hard case.
- 4 of 100 words are numbers (`TEST-` with 6 digits, `CHF 0.01`, `01.01.1970`). 1 of 100 has one wrong letter, like after OCR.
- One page holds the marker `CANARYINDEX` and the words of part 05, section 15.4. Each index must find them.

## Three forms of the field `part`

| Form | Meaning |
|---|---|
| `FULL` | Pieces of 3 characters over the full text, as part 05 says |
| `WORDS` | Pieces only from the list of different words, one small entry per word |
| `NONE` | No pieces. A word part is searched in the word list that Lucene has anyway |

## The search for files in `stream`

nginx deletes the name of a temporary file directly after it made the file. A search by name does not see it. So there are three ways:

1. `find_files.py watch` reads all open files of both containers through `/proc`, and `/tmp`, about every 6 ms.
2. `strace` writes down each file that both containers open.
3. `find_files.py scan` reads each file of both containers after the transfer.

Planted files and a control run with buffering on must be found first.

## Not covered

S3, the database, the vault keys and the locking of the upload stream. A folder and a small program in memory stand for S3.
