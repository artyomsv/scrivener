# R06: Leak of a secret, security alarm, data breach

Checked: 25 December 2026. Rules: [part 09](../spec/09-build-deploy-operate.md), sections 12.2 and 19.2. **Nobody has tried this page on a running stack yet.**

This page is public. Never write a name, an address, a host or an incident here. The contact list and the notes of an incident are outside the repository, encrypted, and must open when our systems are down.

- "Later" marks a step whose program or place does not exist yet. The issue beside it makes it.
- Commands are for the local stack with `TEST-` data. In every other stage, a person does the same step with the deployment of that stage. It is outside this repository ([E36-13](https://github.com/artyomsv/scrivener/issues/668)).

## 1. First hour

1. Write down the time and what you saw. Continue these notes until the end: what, when, who.
2. Open the contact list. Tell the product owner. Today this is the same person as the operator.
3. Stop the damage before you look for the reason:

| What you see | Do now |
|---|---|
| One secret is known to others | Section 3, the row of this secret |
| Somebody may be on the server, or the web app was changed | Stop `web` and `vault-service`. Then nobody can enter a vault code on a false page, and no vault is open in the memory of the service |
| Somebody uses the login of a user | [R09](R09-new-user-lost-factor.md), section 4 |
| Only an alarm | Section 2 |

```bash
docker compose -f deploy/local/compose.yml stop web vault-service
```

4. Keep the traces. Do not delete a volume, a log or a server. Copy them to a place that only you can read. The technical logs live max 14 days, the login events of Keycloak 30 days, the access log 12 months. `docker compose down` deletes the logs of the containers, so copy them first.
5. Start section 4 in the same hour. The report does not wait for the reason.

A vault session ends after 60 minutes at the latest (L02). After that, stolen cookies open no vault. But the login itself lives up to 10 hours: end it ([R09](R09-new-user-lost-factor.md), section 4).

## 2. Security alarm

An alarm says its kind and the time, no user. The user is in the access log, as a random log ID. `vault_epoch_wrong` is only in the technical log, without a user. Later: the alarms ([E30-02](https://github.com/artyomsv/scrivener/issues/637)), the rules ([E30-03](https://github.com/artyomsv/scrivener/issues/641)) and the messages ([E31-17](https://github.com/artyomsv/scrivener/issues/689)).

| Kind | Possible harmless reason | If you find none |
|---|---|---|
| `many_not_found` | Fault in our page after a release | Somebody tries IDs of others. End the login of this user ([R09](R09-new-user-lost-factor.md), section 4) |
| `many_failed_unlocks` | The user has an old code in the password app | Somebody has the login, not the vault code. Ask the user if it was him; never ask for the code |
| `method_list_damaged` | Fault in a migration or a restore | Somebody wrote to the database. Stop `vault-service`, section 4 |
| `second_key_refused` | Fault in the runner | The runner is hacked. Stop the runner, change its secret, section 4 |
| `isolation_not_proven` | A new cluster or network plugin | Stop the runner. No job runs until the probe is good |
| `session_mismatch` | Two logins in one browser | Somebody has a stolen cookie. End the login of this user |
| `session_row_damaged` | Fault in a release that changes the session rows | Somebody wrote to the database. Stop `vault-service`, section 4 |
| `old_key_left` | A fault in our code at the end of a key change | Somebody wrote to the database. Do not delete the row. Stop `vault-service`, section 4 |
| `old_row_unreadable` | A fault in our code during a key change | Somebody wrote to the database. Delete nothing, make a backup, section 4 |
| `key_change_stopped` | A fault in our code, or the user opens the vault only for a short time | Do the steps of [R11](R11-key-change-stopped.md). Somebody wrote to the database: section 4 |
| `vault_epoch_wrong` | None | Somebody wrote to the database. Stop `vault-service`, section 4 |
| `corpus_signature_wrong` | A release was signed with a new key that the service does not know | Somebody changed the corpus. Change the database passwords |
| `object_changed` | Damaged disk | Somebody wrote to the file storage. Change the S3 keys, section 4 |
| `old_record` | A restore a short time ago | Somebody put old rows back. Stop `vault-service`, section 4 |

One alarm with a proven harmless reason ends here, with a line in the notes. "Probably harmless" is not proven.

## 3. Which secret, what a thief can do, how to change it

**No secret of this table opens a vault.** A test tries all secrets of the local stack on two vaults, and none opens a record (T-CPY-02). The full proof is not there yet: [what is open](../UNVERIFIED.md#part-10-testing-and-quality). For the backup it is: no secret of the server opens a dump (T-CPY-05). A thief can still read the [readable fields](../architecture.md#49-data): who uses the app, when, and how much.

A secret in a Git commit, a log or a chat has leaked, also when you deleted it a minute later. Change it.

| Secret | What a thief can do with it | How to change it |
|---|---|---|
| Password `docvault_migrate` | Change and delete all tables, and switch off the wall between users | A |
| Password of the superuser of PostgreSQL | Everything in both databases, also read and change the logins | Local: B. Other stages: `\password` in `psql`, then the secret of the deployment. Then A for all roles, and D, F and C |
| Password of the role `keycloak` | Read and change all logins: names, password hashes, keys of the second factors, signing keys of the realm, client secrets. Log in as any user | A, then D, F for all three clients, and C |
| Passwords `docvault_app`, `docvault_worker` | `docvault_app`: read the readable fields, change or delete rows of all users. `docvault_worker`: only the columns for background work | A |
| Password `docvault_logclean` | See the times in the access log, and delete lines that are older than 12 months | A |
| Passwords `docvault_backup`, `keycloak_backup` | `docvault_backup`: read all rows of all tables of `docvault`. `keycloak_backup`: read all rows of Keycloak, with the logins. The content of vaults stays locked | A. If Keycloak was read: also D, F for all three clients, and C |
| S3 key "app" | Load all locked files. Replace or delete them, and change the delete list in the bucket `control` | E. Then compare the objects with the backup, and the two delete lists (section 7) |
| S3 key "admin" | The same, and delete the buckets. Only in the local stack | E |
| S3 key "backup" | Load and delete the locked backups, and write false files to the backup place | Local: E. Other stages: a new key at the backup place. Then a new backup, and a restore test before you trust it |
| S3 key "backup_read" | Load all locked files and the delete list. Change nothing | E |
| S3 key "backup_status" | Write a false `ops/backup-status.json`, so nobody sees that the backup is old | E. Then run the backup and compare its end time with the dumps |
| Client secret `docvault-web` | Pretend to be the app at the login. Useful only with a stolen login code | F |
| Client secret `docvault-accounts` | Change, reset and **delete** all logins. A deleted login does not come back, and its vault finds no owner | F. Then compare the users with the last backup, delete users that nobody knows, and do C |
| Client secret `docvault-runner` | Ask `vault-service` for jobs as a false runner, and disturb them | F |
| Client secret `docvault-setup` (file `keycloak_admin`) | Everything in Keycloak | Local: B. In other stages this client is deleted after the set-up. If it is still there, delete it. Look for admin accounts and clients that nobody knows. Then D, F for all three clients, and C |
| AI provider key | Use AI at our cost, and see what the account of the provider shows. The provider keeps requests by its own rules | **First** block the key at the provider, then make a new one. Read the bill. Its place comes later ([E20-15](https://github.com/artyomsv/scrivener/issues/440)) |
| Corpus signing key | Sign false tax rules, if he can also write to the database | H. Then check each release and sign it again: later ([E23-09](https://github.com/artyomsv/scrivener/issues/494)) |
| Private keys of certificates | Pretend to be this service. With the key of `web`: a false page that takes vault codes | G. For a public certificate, also revoke it at the CA. With the key of `web`: tell the users, section 5 |
| Public backup key | Nothing. It is not secret | No change |
| Private backup key | Open each backup dump that he also has: readable fields and logins. The content of vaults stays locked | Later ([E15-01](https://github.com/artyomsv/scrivener/issues/318)): new key pair, new backup. Keep the old key offline until the old backups are gone (35 days). If somebody has a dump of Keycloak: also D, F for all three clients, and C |

Two more secrets:

| Secret | What a thief can do with it | How to change it |
|---|---|---|
| Private key of the local CA (`secrets/tls/ca.key`) | Make certificates for `localhost` names that your browser trusts | G, and remove the old CA from the browser |
| Release key | Sign a false release. The deployment still needs a person | [Part 11](../spec/11-ci-cd-and-release.md), "New release key". Later ([E36-05](https://github.com/artyomsv/scrivener/issues/662)) |

### Ways to change it

**A. Password of a database role.** The files are `db_migrate`, `db_app`, `db_worker`, `db_logclean`, `db_backup`, `db_keycloak`, `db_keycloak_backup`. `db-init` sets the new password at the next start. The data stays.

```bash
docker compose -f deploy/local/compose.yml down
rm deploy/local/secrets/db_app
deploy/local/init.sh
docker compose -f deploy/local/compose.yml up -d
```

**B. `db_superuser` or `keycloak_admin`, only the local stack.** They are read only at the first start. **This deletes all data and all logins:**

```bash
docker compose -f deploy/local/compose.yml down --volumes
rm deploy/local/secrets/db_superuser
deploy/local/init.sh
docker compose -f deploy/local/compose.yml up -d
```

**C. All logins.** In the admin console, realm `docvault`: Sessions > Action > "Sign out all active sessions". Then each user gets a new password and a new second factor ([R09](R09-new-user-lost-factor.md), section 3).

**D. Signing keys of the realm.** They are in the database of Keycloak. Realm settings > Keys > Providers > "Add provider": a new key with a higher priority. Then delete the old one at once. Do this before you sign out the users.

**E. S3 key.** As A, with the file `s3_app`, `s3_admin`, `s3_backup`, `s3_backup_read` or `s3_backup_status`.

**F. Client secret.** Keycloak keeps these secrets readable in its database, so who read the database has them too. The console: Clients > the client > Credentials > "Regenerate". Put the new value into the secret of the service, then restart the service. On the local stack, Keycloak reads the files `oidc_*` only at the first start, so use B with this file.

**G. Certificate.** As A, but delete `<service>.crt` and `<service>.key` in `deploy/local/secrets/tls`. For a new CA delete the whole folder `tls`, then add the new CA to the browser ([local stack](../../deploy/local/README.md#add-the-ca-to-the-browser)).

**H. Corpus signing key.** As A, with the file `corpus_signing_key`. `init.sh` makes a new key pair. Do not put the old public key into `docvault.corpus.old-public-keys`: a thief can still sign with the old key ([part 09, section 12.2](../spec/09-build-deploy-operate.md#122-secrets)). From then on the old signatures are not valid.

For C, D and F you need an account for the admin console. The repository has no command that makes one, and nobody has tried these three ways here. The names of the buttons are from the [Keycloak guide](https://www.keycloak.org/docs/latest/server_admin/index.html), read on 25 December 2026.

After each change: the old secret must be refused, the app must be ready, and the notes have the time.

## 4. Data breach: decide and report to the FDPIC

**A lawyer has not checked this section** (question for [E31-24](https://github.com/artyomsv/scrivener/issues/696)). It is our reading of these sources, all read on 25 December 2026:

| Source | Address |
|---|---|
| Data protection act (FADP, SR 235.1), Art. 5 and 24, version of 7 July 2025 | <https://www.fedlex.admin.ch/eli/cc/2022/491/en> |
| Data protection ordinance (DPO, SR 235.11), Art. 15, version of 1 December 2025 | <https://www.fedlex.admin.ch/eli/cc/2022/568/en> |
| Page of the FDPIC "DataBreach" | <https://www.edoeb.admin.ch/en/databreach-4> |
| Guidelines of the FDPIC on Art. 24, version 1.2 of 23 April 2025 | <https://www.edoeb.admin.ch/en/guidelines-data-breach> |

The English text of a Swiss act has no legal force; the German, French and Italian ones have. Look at the sources again before you report.

**Is it a breach?** Yes, if personal data was lost, deleted, destroyed, changed, or seen by somebody without the right, by accident or on purpose (Art. 5 letter h). Lost data without a backup is a breach too.

**Must we report?** Yes, if a **high risk** for the persons is likely (Art. 24 para. 1). The law gives no number of hours: "as quickly as possible".

| Case | Our first answer |
|---|---|
| Somebody read open content: a hacked server while vaults were open, a changed web app, a mix-up between two users | Report. Tax papers can show health and religion |
| Somebody has names or logins of users | Look at each case. It shows who uses the app. In doubt report |
| Somebody has only locked content, and no vault code or recovery key | The guidelines (1.6.1) say that lost data that is well encrypted needs no report. Our copies also hold readable fields, so look at these alone |
| Content is lost for ever | Look at each case. In doubt report |

- Do not count measures that you only plan. Do not wait for the end of the search. When you are not sure and cannot exclude a high risk soon, report.
- We are the controller, so we report. If the host or the AI provider has the breach, it must tell **us** as quickly as possible, and we report (Art. 24 para. 3).

**How:**

1. Collect what you know. Leave a gap where you know nothing; missing parts may follow (DPO Art. 15 para. 2).

| Field (DPO Art. 15 para. 1) | From |
|---|---|
| a. Form of the breach | Notes |
| b. Time and duration | Notes, logs |
| c. Kind and rough amount of data | [Readable fields](../architecture.md#49-data), notes |
| d. Kind and rough number of persons | Keycloak. A paper can also name a partner, children or an employer |
| e. Consequences and risks for them | The table above |
| f. What we did and plan | Notes, section 3 |
| g. Name and contact of one person | Contact list |

2. Fill in the form of the FDPIC: <https://databreach.edoeb.admin.ch/report>. It is only for controllers and for reports that the law demands. It needs a current Chrome, Firefox, Edge or Safari. A voluntary report goes another way: look at the page of the FDPIC.
3. Write no vault content and no secret into it. Reports can become public under the law on freedom of information.
4. Load the confirmation and put it to the notes.
5. Send missing parts as a follow-up in the same portal.

For an exercise, write the same fields into a draft. **Never send an exercise through the portal.**

## 5. Tell the users

We must tell them if they need it to protect themselves, or if the FDPIC asks for it (Art. 24 para. 4). This is a separate question: it can be needed without a report. Always tell them if they must change something.

Use simple words and tell each user directly: what happened, what it can mean, what we did and plan, and a contact person (DPO Art. 15 para. 3). Add what the user must do:

| Case | The user |
|---|---|
| Login data was seen | Gets a new password and a new second factor |
| A vault code may be known: false page, changed web app | Replaces the vault code and the recovery key in the app |
| The memory of the server was read while the vault was open | The same. The vault key itself is then known, so a new code alone is not enough. Later: "Lost or stolen" ([E31-05](https://github.com/artyomsv/scrivener/issues/678)) |

Never ask a user for the vault code or the recovery key, also not "to check it". Say in the message that we never ask, because false messages often follow a breach.

## 6. End

1. Start again only when the reason is gone and each secret that was in reach is changed.
2. Write the record: what happened, what it caused, what we did. The law demands it for each breach, and for at least two years from the report (DPO Art. 15 para. 4). Keep it outside the repository, also when you did not report, with the reason.
3. Make an issue for each weakness, without details that help a thief. A weakness that is still open does not belong into a public issue.
4. Correct this page.

Once a year: the exercise T-MAN-04, from an alarm to the draft of the report. First one: [E31-28](https://github.com/artyomsv/scrivener/issues/700).

## 7. Compare the two delete lists

A false entry in the bucket `control` deletes a good record after the next restore. The backup place has a copy of the list. Do this after a theft of the S3 key `app`, or when [R03](R03-restore.md) sends you here. CI runs only the command of step 1. `storage` is the command of [R02, section 6](R02-backup-failed.md#6-commands-for-a-person-on-the-local-stack). During a restore, put the **old** name of the bucket (R03, section 2) in the place of `control`.

1. Compare. An error at the end only says that there are differences:

   ```bash
   storage check s3:backup-control/deleted/ s3:control/deleted/ --combined - </dev/null
   ```

   | Line | It means |
   |---|---|
   | `= <file>` | The same in both. It can still be false in both: step 3 finds this |
   | `+ <file>` | Only in the copy. Normal only for an entry of about 40 days. Else somebody deleted it in the live bucket. The restore takes it from the copy |
   | `- <file>` | Only in the live list. Normal after the last backup, if the copy has this ID on no other day (step 2). Else look at it as in step 2 |
   | `* <file>` | Different. Look at it as in step 2 |

2. Show the file in both places. The name of the file is an ID. Is only `at` another time? Then all is right. Another `targetId`, `vaultId`, `sub` or `targetType`: one of the two is false.

   ```bash
   storage cat s3:backup-control/deleted/<file> </dev/null
   storage cat s3:control/deleted/<file> </dev/null
   ```

   **The same ID can also be there on another day**, for example when `restore lists` shows a file as `changed` or `unclear`. Step 1 compares only files of the same day, so it shows such a file with `-` or `+`, and the command above finds it in only one place. So search for the ID on all days, in both lists, and show each file that you find. Two files with the same ID and only another `at` are normal:

   ```bash
   storage lsf -R --files-only s3:backup-control/deleted/ --include '<ID>.json' </dev/null
   storage lsf -R --files-only s3:control/deleted/ --include '<ID>.json' </dev/null
   ```

3. Find out which one is true. The old database knows it: the ID is the one of its task. During a restore, with the old database of R03, section 7, and the command `stack` of R03, section 1:

   ```bash
   stack exec -T postgres-old bash -c 'PGPASSWORD=$(cat /run/secrets/db_superuser) exec psql -X -At \
     "host=postgres.localhost hostaddr=127.0.0.1 user=postgres dbname=docvault sslmode=verify-full sslrootcert=/run/secrets/tls_ca"' \
     <<<"SELECT target_type, vault_id, coalesce(target_id::text, sub), state FROM vault.deletion_task WHERE id = '<ID>'"
   ```

   No line: the task is older than 30 days, or the account of its user is deleted. Or the entry was never one of ours. The access log has the times of the deletions. You cannot find it out? Treat the entry as false, and tell the owner that its record can come back.
4. Write the whole text of a false entry and its time into your notes. Then delete exactly this file, with all versions, in each place that has it (step 2):

   ```bash
   storage deletefile s3:backup-control/deleted/<file> </dev/null
   storage deletefile s3:control/deleted/<file> </dev/null
   ```

   On the local stack `storage` uses the key `admin`, and it may delete in both places. In every other stage, the person who manages the storage does it. **A wrong deletion here brings a deleted record back, and a false entry that stays deletes a good one for ever.** So two persons look, if you have them.
5. During a restore: start `restore lists` again, and look.
