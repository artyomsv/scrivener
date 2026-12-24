# Changelog fragments

Copied from artyomsv/code-spire, `changelog.d/README.md`, commit `22b0dfa77e39fe1c65f00084e720c78c9e7f0bab`, and changed. The rules are in [part 11, section 8](../docs/spec/11-ci-cd-and-release.md#8-changelog-fragments).

Each change of the product adds **one new file** to this folder. It says what changed and what an operator must do. Two pull requests never change the same file, so they never conflict. The release command joins the files into `CHANGELOG.md` and `releases.json` and deletes them. Nobody changes these two files by hand.

## Name

`<type>-<slug>.md`. The slug starts with a letter or digit, then letters, digits, `.`, `_`, `-`. The name of the branch is a good slug.

| Type | For | In `releases.json` |
|---|---|---|
| `added` | Something new | yes |
| `changed` | Something works in another way | yes |
| `deprecated` | Something will go away | yes |
| `removed` | Something went away | yes |
| `fixed` | A fault that a user or operator can meet | yes |
| `security` | A repaired weakness or better protection | yes |
| `internal` | A change that nobody notices, but that belongs in the record | no, only in `CHANGELOG.md` |
| `none` | Nothing to say | nowhere |

## Text

| Key in the head | Rule |
|---|---|
| `headline` | Required for the first six types. One line, max 100 bytes. Says the result, not the technique |
| `upgrade` | Required for the first six types, permitted for `internal`. One or more of the values below, with commas |
| `refs` | Optional. `owner/repo#N`, with commas |

| `upgrade` | Meaning |
|---|---|
| `none` | An operator does nothing. It stands alone |
| `config` | A new or changed required value or secret name |
| `migration` | A Flyway file |
| `format` | A new version of a locked record, a backup or a job message |

- The body is a list. Each point starts with `- `; more lines of a point are indented. No headings: the release writes them.
- When `upgrade` is not `none`, the body is required and says what the operator does.
- An `internal` fragment needs a body. Its head is optional and has no `headline`.
- A `none` fragment has no head. It holds one short reason: one line, max 100 bytes.
- Refused: a bare number like `#N`, a closing keyword before a reference, the working name of the product (write "the app"), and private data.
- English only. This folder is public.

## Samples

The tests read these samples. The text after `markdown` is the file name.

```markdown added-waiting-mark.md
---
headline: The page shows when a file waits for the next unlock
upgrade: none
refs: owner/repo#0
---
- Before, the file had no mark in the list.
```

```markdown changed-upload-limit.md
---
headline: The upload limit is now a required value
upgrade: config
---
- Set the new value before the update. Without it the service does not start.
```

```markdown deprecated-old-export.md
---
headline: The old form of the export goes away in the next version
upgrade: none
---
```

```markdown removed-old-export.md
---
headline: The old form of the export is gone
upgrade: none
---
- Use the new form.
```

```markdown fixed-lost-mark.md
---
headline: A file keeps its mark after an update
upgrade: migration, format
---
- Make a backup before the update.
  The migration runs at the start of the service.
```

```markdown security-shorter-session.md
---
headline: A session without activity ends earlier
upgrade: none
---
```

```markdown internal-smaller-build.md
- The build has fewer steps.
```

```markdown none-spelling.md
Only the spelling of a comment changed.
```

## Commands

Run them from any folder of the repository. They need Node and Git.

```bash
node tools/changelog/changelog.mjs new added waiting-mark "The page shows when a file waits"
node tools/changelog/changelog.mjs new none spelling "Only the spelling of a comment changed."
node tools/changelog/changelog.mjs validate
node tools/changelog/changelog.mjs next
node tools/changelog/changelog.mjs release 0.0.1
node tools/changelog/changelog.mjs check-release 0.0.1
node tools/changelog/changelog.mjs section 0.0.1
```

- `new` writes the file with your text and `upgrade: none`. Does an operator have to do something? Then change `upgrade` and write the body.
- `next` prints the smallest permitted version of the next release. The middle number grows with `added`, `changed`, `deprecated`, `removed`, or an `upgrade` that is not `none`. The last one grows in all other cases.
- `release` writes `CHANGELOG.md` and `releases.json` and deletes the fragments. It refuses a used version, a step that is smaller than `next` prints, and any wrong fragment; then it changes nothing. `--way-back restore --reason "<text>"` (or `forward-only`) chooses a stricter way back than CI calculates.
- `check-release` says if both files agree and hold this version as the newest one. It names each fragment that came too late.
- `section` prints the text for the GitHub release, with the late fragments.

CI also runs `gate`. It is red when a product file changed and the pull request has no new fragment, or when the value of `upgrade` does not fit the change: `migration` for a file in `db/migration/`, `config` for a new required value or secret, `format` for a new sample in `testdata/formats/`. No label and no commit text switches it off. The list of files that need no fragment is in [part 11, section 8.4](../docs/spec/11-ci-cd-and-release.md#84-gate-and-exceptions).

```bash
node tools/changelog/changelog.mjs gate --base "$(git rev-parse origin/master)" --head "$(git rev-parse HEAD)"
```

`validate` checks every file in this folder and names every wrong one. The local hook runs it with `--staged` for the staged files. The private data rules are the ones of `ci/secret-scan.sh`, so the first run downloads its program. They find forms of numbers, not every private fact: the second reader still reads each fragment.
