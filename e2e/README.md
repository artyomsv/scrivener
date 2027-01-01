# Browser tests

They run in CI against the real local stack: `ci/browser-set.sh` on a pull request, and `ci/full-browser-set.sh` in the full run with Chromium, Firefox and WebKit. The rules are in [part 10, section 14.1](../docs/spec/10-testing-and-quality.md#141-browser-rules) and [part 11, section 7](../docs/spec/11-ci-cd-and-release.md#7-end-to-end-tests).

## Where a test takes its `test` from

| The test needs | File |
|---|---|
| Only a page | `fixtures/listeners.ts` |
| A vault code, without a login | `fixtures/vaultCode.ts` |
| A login | `fixtures/login.ts` |
| A login and a vault in the real service | `fixtures/vaultUser.ts` |

With `fixtures/vaultUser.ts` there are two ways to an open vault:

- `makeVault` of `tests/documents/newVault.ts` makes a new user with a new vault. For a test of the set-up, of the keys or of the main path.
- `openVault(makeVault)` opens the one vault of the worker. The first test makes it, and each later one unlocks it in a new browser. For all other tests. It has no document, and a test must leave it so.

After each test, also a red one, the fixture locks the vault. No test gets the text of a code or key.

## The main path

`tests/mainPath/mainPath.spec.ts` is one unbroken way of a new user through the real service, in English and in German. **A build step is not done before its part is here** ([part 11, section 6.3](../docs/spec/11-ci-cd-and-release.md#63-growth)).

To add the part of a step:

1. Add one `test.step` at the place where a person does it. Its name says what the person does or sees.
2. Add its words to `WORDS`, in both languages.
3. Test only what the step gives to a person. The states, faults and pictures of a page have their own tests.
4. When the last lock comes after your part, look there that nothing of it stays on the page, and after the unlock that it is still there.
5. Look at the time of the set in the summary of the job `browser-set`.

With the last part, the ID `T-UIX-01` comes into the title and leaves `arch/src/test/resources/open-tests.txt`.

To cut the path, from about step 3b on, or earlier when a part of the browser set is over its limit:

1. Take the tag `@pr` away from the unbroken path. Then only the full run has it, in three browsers.
2. Make one file for each part in `tests/mainPath`, with the tag `@pr`. It opens the vault with `openVault` and makes its start state with calls of the public API, never with SQL.
3. The part with the login, the set-up, the lock and the unlock stays whole.
