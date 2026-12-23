# Not verified yet

Claims that nobody has proven, and the proof when it exists. A claim leaves this page when a test in CI covers it.

## Tools in this SHA-256 repository

Rules: [part 11, section 13](spec/11-ci-cd-and-release.md#13-sha-256-rules-d18).

| Tool | Event | Result | Proof |
|---|---|---|---|
| `actions/checkout` v7.0.1 | push | works, 23.12.2026: format `sha256`, 64 characters, event and folder are equal | [run](https://github.com/artyomsv/scrivener/actions/runs/51421593121) |
| `actions/checkout` v7.0.1 | pull request | works, 23.12.2026: format `sha256`, the merge commit has the right two parents | [run](https://github.com/artyomsv/scrivener/actions/runs/51421729599) |
| gitleaks 8.30.1, full history | pull request | works, 23.12.2026: a planted value that a later commit removed is found, with its 64-character commit. The number of scanned commits equals the number of commits with a scannable change. Merges and commits that only delete are not in this number | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196059) |
| Semgrep 1.190.0, `--baseline-commit` | pull request | works, 23.12.2026: only the new finding is reported, the old one is not | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196498) |
| osv-scanner 2.8.1 | pull request | works, 23.12.2026: exit code 1 for a planted old library, 0 without it | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196458) |
| Trivy 0.77.0 on a folder | pull request | works, 23.12.2026: exit code 1 for the same library, 0 without it | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196458) |
| Spotless 8.12.0, Gradle 9.9.4, Java 25 | pull request | works with `lineEndings = UNIX` and without `ratchetFrom`, 23.12.2026: a bad file fails. `ratchetFrom` stops with an error of JGit. The good case failed once in 11 runs, reason unknown | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196429), [failed run](https://github.com/artyomsv/scrivener/actions/runs/51438696642/job/158950118417), [8 repeats](https://github.com/artyomsv/scrivener/actions/runs/51439317062) |
| `docker buildx bake` from the folder, no push | pull request | works, 23.12.2026: the 64-character commit is in the tag and the label; a missing file fails | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196459) |
| `github/codeql-action` v4.39.7 from a workflow | pull request | works, 23.12.2026: GitHub accepted the upload for a 64-character commit; a planted fault is found (not uploaded). On a pull request it reports only changed lines | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196510), [planted fault](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196590) |
| Dependabot updater, command line tool 1.99.0 | pull request | second way works, 23.12.2026: `--commit` refuses 64 characters, `--branch` finds an old npm library and an old action and names the right base commit | [job](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196548), [action](https://github.com/artyomsv/scrivener/actions/runs/51439014505/job/158951196802), [refused](https://github.com/artyomsv/scrivener/actions/runs/51438300240/job/158948752792) |
| Dependabot on GitHub | - | open, needs the owner: merge a `.github/dependabot.yml` to `master` and look at its first pull request (E05-12). For security updates, switch on Settings, Advanced Security, "Dependabot alerts" and "Dependabot security updates" (both are off) | - |
| Draft release | - | open, needs the owner: make one for a `TEST-` tag, then delete it. Signs that it works: the API made release notes for a 64-character `target_commitish` here (nothing is stored), and another SHA-256 repository has published releases | [release of another project](https://github.com/druewilding/graft/releases/tag/v1.8.0) |

**Answer: works.** The repository stays with SHA-256. Two points are open: Dependabot on GitHub and the draft release (E05-20).
