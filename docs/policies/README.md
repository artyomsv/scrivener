# Which control is where

Checked: 24 December 2026, the settings on GitHub on 25 December 2026. This page covers the topics of [compliance.md, section 6.4](../compliance.md#64-what-this-changes-in-the-design) (NFR-38). The other policy pages come later, see [below](#later-pages).

**State today: the project is a design with a first code base. No service runs and no user data is stored.** We design to the controls of ISO/IEC 27001. An audit has not taken place.

## How to read the table

- **Present:** it is on `master` and works now. **Planned:** it does not exist yet. The issue beside it builds it.
- **Proof:** a test or a document that shows that the control works. "Not proven yet" stays until the test is green in a CI log or the document is signed. The test IDs are from [part 10](../spec/10-testing-and-quality.md#21-trace-requirement-part-test); a test ID alone is not a proof.
- Control numbers are from Annex A of ISO/IEC 27001:2022, as in compliance.md. Nobody has compared them with the bought standard yet.

| Owner role | Answers for |
|---|---|
| Product owner | Decisions, law, contracts, money, risks |
| Operator | The running service: accounts, backup, alarms, incidents |
| Maintainer | Code, tests, CI and releases |

Today one person has all three roles. So nobody independent checks this page.

## Controls

| Topic | ISO control | Requirements | Control and place | Owner | State | Proof |
|---|---|---|---|---|---|---|
| Encryption and keys | 8.24 | NFR-01 to NFR-09 | Content is locked with a key that only the user has: `vault-crypto`, `vault-service`. TLS on each connection: `deploy/`. Rules: [part 01](../spec/01-keys-and-sessions.md) | Maintainer | Planned: [E09-04](https://github.com/artyomsv/scrivener/issues/210), [E10-10](https://github.com/artyomsv/scrivener/issues/232), [E13-09](https://github.com/artyomsv/scrivener/issues/291), [E06-17](https://github.com/artyomsv/scrivener/issues/150). External review: [E31-21](https://github.com/artyomsv/scrivener/issues/693) | Not proven yet. T-CRY-01 to T-CRY-08, T-CPY-01 to T-CPY-04, T-KEY-01 to T-KEY-06, T-OPS-11 |
| Access | 5.15, 8.2, 8.5 | NFR-10 to NFR-14, NFR-16, NFR-17 | Login with a second factor: Keycloak realm in `deploy/keycloak/`. No role opens a vault. No permanent admin access to production | Operator | Planned: [E06-14](https://github.com/artyomsv/scrivener/issues/147), [E06-15](https://github.com/artyomsv/scrivener/issues/148), [E08-15](https://github.com/artyomsv/scrivener/issues/206), [E31-19](https://github.com/artyomsv/scrivener/issues/691) | Not proven yet. T-SES-01, T-SES-05 to T-SES-07, T-SES-11, T-ARC-19, T-ISO-03 |
| Users kept apart | 8.22, cloud rule on separation | NFR-10 to NFR-27 | Four walls: DAO filter, row-level security, one key per vault, one sandbox per job. Places: `vault-service`, `sandbox-*`, `gateway` | Maintainer | Planned: [E08-03](https://github.com/artyomsv/scrivener/issues/200), [E08-05](https://github.com/artyomsv/scrivener/issues/202), [E08-14](https://github.com/artyomsv/scrivener/issues/205), [E13-23](https://github.com/artyomsv/scrivener/issues/305), [E17-04](https://github.com/artyomsv/scrivener/issues/361), [E17-18](https://github.com/artyomsv/scrivener/issues/379) | Not proven yet. T-ISO-01 to T-ISO-09, T-SBX-01 to T-SBX-11, T-GTW-01 to T-GTW-08 |
| Logs | 8.15, 8.16 | FR-90, NFR-15, NFR-58, NFR-66 | Access log that the service can only extend, deleted after 12 months (T), with a write-once copy. Technical logs only through `SafeLog`. Alarms: `deploy/alarms/` | Operator | Planned: [E10-03](https://github.com/artyomsv/scrivener/issues/220), [E13-19](https://github.com/artyomsv/scrivener/issues/301), [E04-14](https://github.com/artyomsv/scrivener/issues/116), [E30-03](https://github.com/artyomsv/scrivener/issues/641), [E31-15](https://github.com/artyomsv/scrivener/issues/687), [E31-17](https://github.com/artyomsv/scrivener/issues/689) | Not proven yet. T-ISO-08, T-OPS-05, T-OPS-08, T-OPS-12, T-ARC-06, T-CAN-01 |
| Delete | 8.10 | FR-16, NFR-55, NFR-58 | Deleting destroys the keys first, then objects and rows; backups end after max 35 days (T). Exceptions: the access log, and a stopped backup until a person has looked. Place: `vault-service`, `deploy/ops/` | Maintainer | Planned: [E12-12](https://github.com/artyomsv/scrivener/issues/273), [E14-08](https://github.com/artyomsv/scrivener/issues/313), [E14-11](https://github.com/artyomsv/scrivener/issues/316), [E15-07](https://github.com/artyomsv/scrivener/issues/324), [E15-13](https://github.com/artyomsv/scrivener/issues/330) | T-OPS-02 for the age of backups (`ci/test-local-stack.sh`). T-DOC-13 for the deletion of an account, in the tests of the service (`AccountDeletionStopsTest`, `AccountDeletionTest`). The rest is not proven yet: T-DOC-12, T-OPS-03 |
| Backup and recovery | 8.13, 5.30 | NFR-54 | Encrypted backup each day, restore test each night and by hand each quarter. Place: `deploy/ops/`, runbooks R02 and R03 | Operator | Planned: [E15-03](https://github.com/artyomsv/scrivener/issues/320), [E15-06](https://github.com/artyomsv/scrivener/issues/323), [E15-12](https://github.com/artyomsv/scrivener/issues/329), [E15-15](https://github.com/artyomsv/scrivener/issues/332), [E31-18](https://github.com/artyomsv/scrivener/issues/690) | The backup: T-OPS-02 (`ci/test-local-stack.sh`), T-CPY-05 (`BackupCopyTest`). The restore is not proven yet: T-OPS-03, T-MAN-03 |
| Safe development | 8.25, 8.28 | NFR-63 | **Present:** `ci.yml` with format, lint, build, tests and the gate job; the secret scan, `ci/secret-scan.sh`; the rules in [AGENTS.md](../../AGENTS.md); the required checks `ci gate`, `security gate`, `images gate` and `cluster gate`, and the other [settings on GitHub](#settings-on-github). **Planned:** the other scans | Maintainer | Present in part. Planned: [E05-06](https://github.com/artyomsv/scrivener/issues/95), [E05-07](https://github.com/artyomsv/scrivener/issues/96), [E05-15](https://github.com/artyomsv/scrivener/issues/128), [E05-30](https://github.com/artyomsv/scrivener/issues/109) | Self-tests with planted faults: `ci/test-job-scripts.sh`, `ci/test-static-scripts.sh`, `ci/test-secret-scan.sh`, and T-ARC-17 for fixed versions. The rest is not proven yet: T-OPS-09 and the other scans |
| Change management | 8.32 | NFR-38 | The change record has three parts. **Present:** the pull request with its reason, its review and its CI runs; one fragment in `changelog.d/` for each change of a product file, which the changelog gate in `ci.yml` demands. **Planned:** `CHANGELOG.md` and `releases.json`, which say what is in each version. The command that writes them is present, but there is no release yet | Maintainer | Present in part. Planned: [E36-04](https://github.com/artyomsv/scrivener/issues/180), [E36-06](https://github.com/artyomsv/scrivener/issues/663) | Self-tests with planted faults: `tools/changelog/test/`. The rest is not proven yet: the first release |
| Separate systems | 8.31, 8.33 | NFR-40, NFR-43 | No real data in tests or CI. **Present:** the rule in AGENTS.md; `ci/file-guard.sh` refuses documents and pictures outside their permitted places; `ci/official-samples.sh` refuses an official sample in Git without a permission. **Planned:** an own system for real papers with written consent | Maintainer | Present in part. Planned: [E30-18](https://github.com/artyomsv/scrivener/issues/653), [E30-26](https://github.com/artyomsv/scrivener/issues/669) | Self-tests with planted faults: `ci/test-file-guard.sh`, `ci/test-official-samples.sh`. The rest is not proven yet: T-QUA-01 to T-QUA-07, document for the consent |
| Suppliers | 5.19 to 5.23 | NFR-31, NFR-35 | List of suppliers, and a contract with the host, the backup place and the AI provider. The AI provider passes the same check as the host. Contracts are kept outside the repository | Product owner | Planned: [E03-15](https://github.com/artyomsv/scrivener/issues/80), [E31-10](https://github.com/artyomsv/scrivener/issues/683), [E31-26](https://github.com/artyomsv/scrivener/issues/698) | Not proven yet. T-UIX-08, T-MAN-05 |
| Incidents | 5.24 to 5.28 | NFR-34 | **Present:** [runbook R06](../runbooks/R06-leak-alarm-breach.md) with the report to the FDPIC. Nobody has tried it, and a lawyer has not checked it. **Planned:** a contact list outside the repository, and an exercise each year | Operator | Present in part. Planned: [E31-28](https://github.com/artyomsv/scrivener/issues/700) | Not proven yet. T-MAN-04 |
| Privacy | 5.34 | NFR-30 | Impact assessment and list of processing; privacy page in the app | Product owner | Planned: [E31-23](https://github.com/artyomsv/scrivener/issues/695), [E07-23](https://github.com/artyomsv/scrivener/issues/197), [E31-25](https://github.com/artyomsv/scrivener/issues/697) | Not proven yet. T-MAN-05, T-UIX-08 |

## Settings on GitHub

`ci/repo-settings-check.sh` compares the settings with [part 11, section 5](../spec/11-ci-cd-and-release.md#5-required-checks-and-branch-rules). It only reads. A person runs it by hand after each change of a setting or a workflow and writes the result here.

| Date | Mode | Result |
|---|---|---|
| 25 December 2026 | A, direct commits | 17 settings as wanted, 4 later, 0 weaker, 0 not read |
| 25 December 2026 | B, pull requests | 23 settings as wanted, 4 later, 0 weaker, 0 not read. One workflow has a path filter and gives no required check: `official-samples.yml` |
| 26 December 2026 | B, pull requests, with the four required checks | 23 settings as wanted, 2 later, 4 weaker, 0 not read. All rules of `master` are as wanted. Two weaker ones: the environment `github-pages` of a test page is not in part 11, and administrators can pass it. It goes away with the page. Two more: the environment `release` did not exist. The owner said yes to it, and it was made for the owner on the same day. Its settings were read back: only tags `v*`, the owner approves each run, and administrators cannot pass it. It holds no secret yet. The check runs again when the page is gone |
| 26 December 2026, after 20:47 UTC | B, pull requests, with the four required checks | 0 weaker, 0 not read, 2 later (the two rows for `ai-quality`). The test page is offline: GitHub Pages is off, and its branch and the environment `github-pages` are deleted. Only the environment `release` is left |

"Later" means: no workflow needs the setting yet. On 25 December these were the four rows of the environments `release` and `ai-quality`. Since `release.yml` exists, they are only the two of `ai-quality`.

GitHub refused both trials of 24 December 2026, 00:07 UTC, on `master`: a direct push and a force push (rule suites 6059010249 and 6059010925).

## Risk list

The list is not complete: it has only its first entry. Never write a host, an address or a private process here.

| No. | Risk | Chance (low, medium, high) | Damage (low, medium, high) | Control or decision | Owner | State | Last checked |
|---|---|---|---|---|---|---|---|
| 1 | Somebody steals the client secret `docvault-accounts`. He can make users, and he can delete or block each login whose ID he knows. The database of the service holds these IDs. With the ID and the user name he can take over a login: he sets a password and an own second factor. This includes the login of an operator. Then he can plan the deletion of the account, which waits 7 days. He cannot open a vault, list users or make a user an operator | low | high | The client has the smallest right that can delete a user ([part 09, section 11.1](../spec/09-build-deploy-operate.md#111-clients)). Only `vault-service` and Keycloak get the secret. A new secret each year, and at once after a leak. A deleted login comes back only from the backup of Keycloak | Product owner | Open: the product owner has not decided yet | 25 December 2026 |

## Later pages

| Page | Written by |
|---|---|
| Access | Epic [E31](https://github.com/artyomsv/scrivener/issues/31), with [E31-19](https://github.com/artyomsv/scrivener/issues/691) (also the emergency way) |
| Keys | Epic [E13](https://github.com/artyomsv/scrivener/issues/13) for the keys of users, epic [E36](https://github.com/artyomsv/scrivener/issues/35) with [E36-05](https://github.com/artyomsv/scrivener/issues/662) for the release key |
| Development | Epic [E05](https://github.com/artyomsv/scrivener/issues/5), with [E05-18](https://github.com/artyomsv/scrivener/issues/104) (check of the GitHub settings) |
| Suppliers | Epic [E31](https://github.com/artyomsv/scrivener/issues/31), with [E31-26](https://github.com/artyomsv/scrivener/issues/698) |
| Incidents | Epic [E30](https://github.com/artyomsv/scrivener/issues/30), with [E30-05](https://github.com/artyomsv/scrivener/issues/639) |
| Backup | Epic [E15](https://github.com/artyomsv/scrivener/issues/15) |
| Deletion | Epic [E14](https://github.com/artyomsv/scrivener/issues/14) |
| Risk list | On this page until it needs its own. First entry: epic [E06](https://github.com/artyomsv/scrivener/issues/6), with [E06-16](https://github.com/artyomsv/scrivener/issues/149) |

Other day-one lists: the decision log is [decisions.md](../decisions.md). The list of systems and suppliers starts with the supplier page.
