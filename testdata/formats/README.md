# Format samples

One locked record per format version and the `TEST-` key that opens it: `<record type>/v<n>.bin`. Rules: [part 02, section 10](../../docs/spec/02-data-model.md#10-format-versions) and [part 10, section 3](../../docs/spec/10-testing-and-quality.md#3-test-data).

A sample is never changed or deleted, because old records stay in the vaults.

| Sample | Content |
|---|---|
| `upload/v1.bin` | `UploadContentV1` with a value in each field |
| `vault/v1.bin` | `VaultContentV1` with two persons, one without a year of birth |
| `unlock_method/v1.bin` | `UnlockMethodContentV1` with a key number |
| `period/v1.bin` | `PeriodContentV1` with two items that are not needed |
| `filing/v1.bin` | `FilingContentV1` of a year, with two own entries, one with an amount and a note, one with a text |
| `document/v1.bin` | `DocumentContentV1` of an upload, with a value in each field, and an issuer that a person confirmed as missing |
| `value_set/v1.bin` | `ValueSetContentV1` with three values: a checked one with a value in each field that it can have, a calculated one with its steps, and a dismissed one |
| `index_snapshot/v1.bin` | `IndexSnapshotContentV1` with two files |
| `stored_object/v1.bin` | A file as in S3: the stream form, with the text `TEST-content of a stored file` and no class |
| `frozen_filing/v1.bin` | `FrozenFilingContentV1` of a return, with a value in each field: one line of the guide with its calculation, one list with a row of a paper and a typed row |

- `TEST-data-key.hex` is the data key of all samples: the counting bytes `60` to `7f` of part 01, section 21.2. It must never lock anything else.
- Check data: vault ID `00000000-0000-4000-8000-000000000001`, record ID `00000000-0000-4000-8000-000000000003`, part `content` (`values` for `value_set`), record version 1. The record type is the name of the folder.
- The samples above do not come from our Java code. A script with `node:crypto` made the first three after it gave V6 and V7 of part 01, section 21.2. Another one made `period/v1.bin` after it gave the first three again, byte by byte. In the same way, a third one made `filing/v1.bin` after the first four. A fourth one made `stored_object/v1.bin` after it gave the stream V11. A fifth one made `frozen_filing/v1.bin` after the first five. A sixth one made `document/v1.bin` and `index_snapshot/v1.bin` after it gave the first four again. A seventh one made `value_set/v1.bin` after it gave the eight others again that are no stored file. An eighth one gave these nine again, and then made `document/v1.bin`, `filing/v1.bin` and `frozen_filing/v1.bin` new, with the ID of the row above them. No real document was stored before that. So they also test the padding and the lock.
- The content is in `TestContents.java` of `vault-service`, and that of the file in `FormatSamplesTest.java`. A new sample needs an entry there, a row here and `upgrade: format` in its changelog fragment.
