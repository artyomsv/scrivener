# Local stack

Rules: [part 09, sections 8 and 10](../../docs/spec/09-build-deploy-operate.md#8-certificates-and-tls).

## First start

```bash
deploy/local/init.sh
```

It needs Docker and works in Bash on Linux and in Git Bash on Windows. It makes what is missing and never changes a file:

| File in `deploy/local/` | Content |
|---|---|
| `secrets/tls/ca.crt`, `ca.key` | The CA of this computer. It can sign only `localhost` names |
| `secrets/tls/<service>.crt`, `.key` | One certificate per service |
| `secrets/<name>` | One random password per file |
| `.env` | Addresses, and your user and group ID. No secret. `.env.example` lists the names |

- Git ignores all these files. On Linux they have the mode 600. Windows has no such modes: keep the repository in a folder that only you can read.
- To get a new password, delete its file and run the script again. For a new certificate, delete the `.crt` and the `.key`.
- Run it as a normal user, not as root: the containers run as you, because only you can read the secrets. If `compose.yml` says that `DOCVAULT_UID` is missing, delete `.env` and run the script again.
- All certificates end after 1 year. Then delete `secrets/tls`, run the script again, and add the new CA to the browser.

## Start

```bash
ci/build.sh
docker compose -f deploy/local/compose.yml up -d
```

`ci/build.sh` makes our images on this computer. It needs the JDK and the Node of `ci/tools.lock`. Run it again after each change of the code.

At the moment `up` starts PostgreSQL and the S3 storage (SeaweedFS). They have no port on the host and refuse a connection without TLS. Then two jobs run and end: `db-init` makes the databases, the roles and the buckets, and `migrate` makes the tables. Both run at each `up`, and a second run changes nothing. `docker compose -f deploy/local/compose.yml ps --all` must show both with `Exited (0)`. If one failed, `docker compose -f deploy/local/compose.yml logs db-init migrate` says why. `docker compose -f deploy/local/compose.yml down` stops them and keeps the data; with `--volumes` it deletes the data too.

The password of the superuser is set at the first start. If you delete `secrets/db_superuser`, delete the volume too. For the password of another database role, delete its file, then run `init.sh` and `up` again: `db-init` sets the new one.

The S3 keys are read at each start. After a change of `secrets/s3_app` or `secrets/s3_admin`, restart the container `s3`. If Compose says that a file in `secrets/` is missing, run `init.sh` again.

## Backup of the databases

The job `backup` runs only when you start it. It sends a locked dump of `docvault` and one of `keycloak` into the bucket `backup` of the local S3 storage. So this is a trial of the job and no real backup: it lies on the same disk.

Make a key pair once, after `ci/build.sh`, in a folder outside the repository. Then copy only the public key, the text that starts with `age1`:

```bash
(umask 077 && docker run --rm --log-driver none --network none ops-tools:local age-keygen >TEST-backup-key)
grep -o 'age1.*' TEST-backup-key >"$REPOSITORY/deploy/local/secrets/backup_recipient"
docker compose -f "$REPOSITORY/deploy/local/compose.yml" run --rm backup
```

It prints the ID of the run and the hashes. Without the file `TEST-backup-key` nobody can open the dumps.

## Add the CA to the browser

Do this by hand, before you open the app the first time. Add only `ca.crt`, never `ca.key`.

| System | Steps |
|---|---|
| Windows (Chrome, Edge) | Double-click `ca.crt` > Install Certificate > Current User > "Trusted Root Certification Authorities" |
| macOS (Chrome, Safari) | Open `ca.crt` in Keychain Access, keychain "login" > double-click the entry > Trust > "Always Trust" |
| Linux (Chrome) | Settings > Privacy and security > Security > Manage certificates > add `ca.crt` as a trusted authority |
| Firefox | Settings > Privacy & Security > Certificates > View Certificates > Authorities > Import > "Trust this CA to identify websites" |

The entry is named "Local CA, only for localhost names". Remove it when you no longer use the stack.

**Never click a certificate warning away.** A false website could take your vault code. If a warning comes, add the CA first.
