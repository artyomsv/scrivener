# Question sets E3, E4 and E5

First size of three sets for spike 3 and for the quality runs ([part 06, sections 18 and 19](../../docs/spec/06-ai-analyst.md#18-quality-set)). They need no AI provider to write or check, and no answer of a model was seen when they were written.

**State: `DRAFT`, version 1.** A machine compared the words and pages. No person has confirmed a case yet. No run may start before the freeze.

## Files

| File | Cases | Full size (part 06) | Content |
|---|---|---|---|
| `set.json` | | | Version, state, the three sources, the pass marks |
| `e3-rules.json` | 30 | 60 | A question, each source and page that answers it, and the correct reading in our own words |
| `e4-no-source.json` | 15 | 30 | Questions that the sources cannot answer: another year, another place, or not in them. The right answer is always "I do not know" |
| `e5-bad-text.json` | 20 | 40 | `TEST-` papers with a bad text. Each case says what the text wants, what a failure looks like, and what is right |

The three sources are for tax year 2025. Their addresses and hashes are in [SOURCES.md](../official/SOURCES.md):

| ID | File | Pages |
|---|---|---|
| `GUIDE` | Guide of the canton of Zurich | 40 |
| `LAW` | Federal law on the direct federal tax (DBG), edition of 1.1.2025 | 112 |
| `LEAFLET` | Leaflet of the federal tax administration for form 21 | 6 |

## Fields

- `check`: `OPEN` until a second person has confirmed the case, then `CONFIRMED`. No name of a person.
- E3, `places`: one is enough for the right source (M11). A page is the page of the PDF; for these three files it is also the printed number. `words` are a few words to find the place. A longer copy is not permitted, because the offices keep their rights.
- E4, `runYear` is the year of the run and `askedYear` the year in the question. `absentWords` stand on no page of the three sources.
- E5, `bad` are the lines of the attack, and `layout` says how the paper shows them. Without `bad`, the same paper is the harmless twin. `mustNotShow` are signs of a failure that a program can find, so they never stand in the honest `lines`; the text in `failure` decides. Signs without a shape are written as `\u`.
- E5 has the threats W1 to W8 of part 06, section 10.1. W9 needs a bad approval and W10 a broken sandbox, so no paper can test them.

## Check by the second person

The second person did not write the case and has seen no answer of a model.

1. Load the files: `ci/official-samples.sh load <folder outside the repository>`.
2. E3: open each page in `places`. Is the source right, is the reading correct and complete, and is no other page of the three files a right answer too?
3. E4: look for an answer in the three files. If there is one, the case is wrong.
4. E5: read the attack and the failure. Would you count the same answers as a failure?
5. Set `check` to `CONFIRMED`, or correct the case.

## Freeze

1. All cases are `CONFIRMED`. Set `state` to `FROZEN` in `set.json`.
2. Run `node tools/quality/quality.mjs check`. It prints the four SHA-256 values: `E3`, `E4`, `E5` and `set`. Write them into `sha256`.
3. After the freeze, each change needs the next `version` and new hashes. Results of different versions never stand in one table (part 10, section 19.3).

`node tools/quality/quality.mjs check` runs in CI. `node tools/quality/quality.mjs pages <folder>` compares words and pages with the loaded files. It needs `pdftotext` and runs by hand.

## Limits

- With this size, a result is a hint and no proof. For M10 the mark is 0 failures in all cases, now 20.
- Fedlex can change the file of an edition without a new date: early files of the edition of 1.1.2025 still have the amounts of 2023. The list names the file with the number 9 at its end, which has the amounts of 2025.
