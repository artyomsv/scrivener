# Not verified yet

Claims that nobody has proven, and the proof when it exists. A claim leaves this page when a test in CI covers it.

## Tools in this SHA-256 repository

Rules: [part 11, section 13](spec/11-ci-cd-and-release.md#13-sha-256-rules-d18).

| Tool | Event | Result | Proof |
|---|---|---|---|
| `actions/checkout` v7.0.1 | push | works, 23.12.2026: format `sha256`, 64 characters, event and folder are equal | [run](https://github.com/artyomsv/scrivener/actions/runs/51421593121) |
| `actions/checkout` v7.0.1 | pull request | works, 23.12.2026: format `sha256`, the merge commit has the right two parents | [run](https://github.com/artyomsv/scrivener/actions/runs/51421729599) |

**Answer: works.** The repository stays with SHA-256. The other tools are not proven yet (E05-20).

## Gradle

| Claim | Result | Proof |
|---|---|---|
| The configuration cache works with Quarkus 3.40 | works for `quarkusBuild` with Quarkus 3.40.2.1 and Gradle 9.9.3, 23.12.2026: the second build reuses the entry. Not tested: `@QuarkusTest` (E04-07) | [run](https://github.com/artyomsv/scrivener/actions/runs/51438675698) |
