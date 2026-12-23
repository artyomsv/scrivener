# Decisions and open points

## 5.1 Decisions for the owner

| No. | Question | Pick | Other option |
|---|---|---|---|
| D1 | When is data readable on the server? | **DECIDED 23.12.2026:** the AI may read data for the analysis | (closed) |
| D9 | Where is data locked and opened? | **DECIDED 23.12.2026:** on the server, in memory only, in a short session opened with the passkey | (closed) |
| D10 | Where does production run for other users? | Swiss cloud with ISO 27001, 27017 and 27018, for example Exoscale | DOKS in Frankfurt: known to you, but no Swiss region, and no 27017 / 27018 found |
| D11 | When do we get the ISO certificate? | Work by ISO rules from day one; pay for the audit when there are paying users or a bank partner | Certificate before the first external user: more trust, but more cost and time |
| D2 | Where does the code live? | **DECIDED 23.12.2026:** `artyomsv/scrivener`, public during development, private later. Strict licence from day one | (closed). Rules: 5.5 |
| D12 | Which stack? | Fully like code-spire: Java 25, Quarkus, Gradle, React. Without Kafka and event sourcing | A mix with Spring Boot: rejected by the owner on 23.12.2026 |
| D3 | Which AI provider by default? | Swiss-hosted open model, if spike 3 passes. Claude only with user consent | Claude first: likely less work with code-spire, but data goes outside Switzerland |
| D4 | Who uses it first? | Only you. Invited households after the security and law gate (architecture.md, section 4.12), on the host of D10 | Public start at once |
| D5 | How does the return reach the canton? | Fill guide first; electronic filing later | Ask for the Zurich connection now and build it in the MVP |
| D6 | What is the final domain name? | Choose it before step 2 of the build. A later change stops all passkeys | Change later, and each user opens the vault with the recovery key |
| D7 | Which tax cases must the MVP finish? | Tax year 2026, employees with children, German papers | Also foreign property now: more value, much more work |
| D8 | Who approves official sources (corpus editor)? | You, in the MVP | A paid tax expert |

**Goal set by the owner (23.12.2026):** if the database or the file storage is stolen, the data stays encrypted and not readable. AI analysis of the data is permitted.

**Compliance wish of the owner (23.12.2026):** FINMA, ISO/IEC 27001, 27017 and 27018. See compliance.md for what this means.

## 5.2 Assumptions (say if one is wrong)

2. "Not possible to restore the data" is about *stored* data. A job may read data for a short time after the user agrees.
3. If a user loses all keys, the data is lost. This is wanted.
4. The product is for private persons, first for tax in Zurich. Later it may process other documents and serve other countries (owner, 23.12.2026). The name is one English word, without "tax" or "Swiss".
5. One user has one vault. The partner gets access in a later step.

## 5.3 Not verified

| Point | How to close it |
|---|---|
| Terms, price and tests for the Zurich filing connection | Ask the tax office (address in leaflet 109c.3) |
| Liability, permits, copies of official guides | Lawyer |
| gVisor or Kata on DOKS | DigitalOcean support, or a test node |
| Quality and price of Swiss-hosted AI models | Spike 3 |
| Passkey PRF on Safari and Firefox: sources disagree | Spike 1 |
| OCR time and memory | Spike 2 |

## 5.5 Rules while the repository is public

1. Licence: "All rights reserved" (source visible, no right to use, copy or sell). A lawyer checks the text before launch. GitHub users can still view and fork a public repository.
2. No real tax papers, no private data, no secrets. Secret scan runs before each commit and in CI.
3. No self-hosted runner for this repository. A stranger could try to run code on a private network through a pull request.
4. No outside contributions, so all rights stay with the owner.
6. Going private later does not take back [public forks](https://docs.github.com/en/pull-requests/collaborating-with-pull-requests/working-with-forks/what-happens-to-forks-when-a-repository-is-deleted-or-changes-visibility) or copies.
7. Go private at the latest before the first external user.
