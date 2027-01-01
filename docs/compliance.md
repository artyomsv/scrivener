# Compliance: FINMA, ISO and data protection

Checked: 23 December 2026. This is not legal advice. A lawyer and an auditor must confirm it.

## 6.1 Short answer

| Name | What it is | Does it apply to us? |
|---|---|---|
| **FADP** (Swiss data protection law, DSG) | Law | **Yes, from the first external user.** |
| **FINMA** | Authority for banks, insurers and other finance companies | **Probably not directly.** Only through a bank or insurer that buys our service |
| **ISO/IEC 27001** | Standard for how a *company* manages security. Can be certified | By choice. Good for trust; banks will ask for it |
| **ISO/IEC 27017** | Extra security controls for cloud services | By choice, on top of 27001 |
| **ISO/IEC 27018** | Rules for a cloud provider that handles personal data *for its customers* | Applies to our host. Applies to us if we work for banks or fiduciaries |

**Do not write today:** "FINMA compliant" or "ISO certified". Write: "Designed to ISO/IEC 27001 controls. Not certified yet."

## 6.2 FINMA

- FINMA licenses [banks, insurers, fund companies, portfolio managers, trustees and others](https://www.finma.ch/en/authorisation/types-of-licensing/). The page does not name tax software or IT providers.
- We found no general "FINMA certificate" for software.
- If a **bank or insurer** uses our service, it must follow [FINMA Circular 2018/3 on outsourcing](https://assets.kpmg.com/content/dam/kpmg/ch/pdf/finma-circular-2018-03-en2.pdf). Then it asks us for a contract, full audit rights for itself, its auditor and FINMA, security proof, and rules for data in other countries. Banks also follow [Circular 2023/1](https://pwc.ch/en/insights/fs/finma-update-data-strategy-and-data-management.html) on critical data.
- **Stay outside a FINMA licence (lawyer must confirm):** never hold or move client money, never manage assets, never give investment advice, never sell insurance. A paid subscription to our own app is a different thing.

**Pick:** design so that we *can* pass a bank check later. Do not build a FINMA project now.

## 6.3 ISO

- A certificate is for the [management system of an organisation](https://www.sqs.ch/en/services/products/isoiec-270012022), not for an app. So a company must own the app. Which company is an open point.
- One Swiss certifier says: preparation usually takes 6 to 12 months; the certificate is valid for 3 years, with a smaller audit in each of the two years between.
- Current versions: ISO/IEC 27001:2022, [ISO/IEC 27017:2026](https://www.iso.org/standard/27017) (new since July 2026), [ISO/IEC 27018:2025](https://www.iso.org/standard/27018). Do not work with older 27017 or 27018 texts.
- 27017 and 27018 are guides. Some certifiers check them together with 27001; ask for this in the offer.
- **Role question:** for private users we decide why and how data is used, so we are the *controller*. 27018 is written for the *processor*. For our controller role, also look at ISO/IEC 27701 (privacy management).
- A certified host does not make us certified. It covers its part (building, hardware, platform). We must cover the app, access, people and processes.

## 6.4 What this changes in the design

Control numbers are from Annex A of ISO/IEC 27001:2022. Check them against the bought standard.

| Topic | ISO control | What we do | Where |
|---|---|---|---|
| Encryption and keys | 8.24 | User key, written key policy, change of keys | NFR-01 to 09 |
| Access | 5.15, 8.2, 8.5 | Keycloak with strong login for operators, no permanent admin access to production | NFR-10 to 14, NFR-16, NFR-17 |
| Users kept apart | 8.22, cloud rule on separation | DAO, row-level security, key per vault, sandbox per job | NFR-10 to 27 |
| Logs | 8.15, 8.16 | Access log that nobody can change later, alarms. The log uses a random ID per user; the link to `sub` is in a normal table and is deleted with the account. The log is deleted after 12 months (T). The privacy notice says this. The production S3 service must support object lock; the lock time is fixed and limited | FR-90, NFR-15, NFR-58, NFR-66 |
| Delete | 8.10 | Delete also from backups after max 35 days (T). Exceptions: the access log, and a stopped backup until a person has looked | FR-16, NFR-55, NFR-58, architecture.md 4.13 |
| Backup and recovery | 8.13, 5.30 | Daily backup, tested restore | NFR-54 |
| Safe development | 8.25, 8.28, 8.32 | Review, scans, CI gates, change record | NFR-63 |
| Separate systems | 8.31, 8.33 | No real data in test systems or CI. One exception: the quality test set of NFR-40, with written consent, encrypted, outside the repository | NFR-40, NFR-43 |
| Suppliers | 5.19 to 5.23 | List and contract for host and AI provider | NFR-31, 35 |
| Incidents | 5.24 to 5.28 | Plan, contact list, exercise each year | NFR-34 |
| Privacy | 5.34 | Impact assessment, list of processing | NFR-30 |

The AI provider is a supplier too. It must pass the same check as the host.

## 6.5 Steps

| When | What | Done when |
|---|---|---|
| From day one | Folder with short policies, risk list, list of systems and suppliers, decision log. Technical controls from 6.4 | Each control has an owner and a proof |
| Before the first external user | Impact assessment, privacy notice, contracts with host and AI provider, incident plan, external security test, lawyer check | The gate in architecture.md, section 4.12, is passed |
| Paying users or a bank partner | Choose a certifier, internal audit, certificate for 27001 with 27017 and 27018 | Certificate |
| A bank asks | Contract with audit rights by Circular 2018/3 | Bank approves |

## 6.6 Not verified

- If any part of the service needs a licence: lawyer.
- Which certifier checks 27017:2026 and 27018:2025, and the price: ask for two offers. See 6.7 for the price range.
- Certificates of the host: ask for the documents and check that they cover the services that we use.
- Infomaniak (possible AI provider) lists ISO 27001; 27017 and 27018 were not found.
- If Art. 4 of the Swiss data protection ordinance (logs kept at least one year, separate from the system) applies to this app: lawyer. The [text](https://datenrecht.ch/en/gesetzestexte/dsv/) was not read on the official site.

## 6.7 Cost of ISO/IEC 27001 (rough, 23.12.2026)

These are prices from Swiss consultants' web pages, not offers. The consultants sell this service. The numbers differ much.

| Item | CHF |
|---|---|
| Certification audit, first time | 5,000 to 30,000; most often about 8,000 to 20,000 |
| Smaller audit, each of the next 2 years | 4,000 to 10,000 per year |
| Check of the gaps before the start (optional) | 6,000 to 15,000 |
| All first-time costs for a normal small or medium company, with consultants | 50,000 to 200,000 |
| Extra for 27017 and 27018 | No price found |

Calculated: audits for 3 years = about 16,000 to 40,000 (first audit 8,000 to 20,000, plus 2 x 4,000 to 10,000). Own work, tools and consultants are extra. No reliable price for a company of 1 to 10 people was found.

Sources: [guido-marsch.com](https://guido-marsch.com/iso-27001-kosten-schweiz/), [redteampartners.ch](https://redteampartners.ch/field-notes/iso-27001-zertifizierung-schweiz/), [alpineexcellence.ch](https://alpineexcellence.ch/ratgeber/iso-27001-aufwand-kosten/), [it-provider.ch](https://it-provider.ch/blog/iso-27001-schweiz-aufwand-kosten), [giar.digital](https://giar.digital/blog/iso-27001-kmu-schweiz).
