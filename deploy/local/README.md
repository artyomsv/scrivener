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
| `secrets/corpus_signing_key` | The key pair that signs the official sources. Not a password |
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

`ci/build.sh` makes our images on this computer. It needs Linux, the JDK and the Node of `ci/tools.lock`. Run it again after each change of the code. On Windows see the next section.

The first `up` needs some minutes. It ends when the app is ready:

| Service | What it does |
|---|---|
| `postgres`, `s3` | The storages. No port on the host |
| `db-init`, `migrate` | Two jobs that make the databases, the roles, the buckets and the tables, and then end. They run at each `up`, and a second run changes nothing |
| `keycloak` | The login, on `https://id.localhost:8444` |
| `vault-service` | The app |
| `web` | The way to the app, on `https://app.localhost:8443` |

All ports are open only for this computer. Look at the states with:

```bash
docker compose -f deploy/local/compose.yml ps --all
```

`db-init` and `migrate` must show `Exited (0)`, the others `healthy`, and `web` only `Up`. If one is missing, its log says why: `docker compose -f deploy/local/compose.yml logs keycloak vault-service`.

| To | Command |
|---|---|
| Stop and keep the data | `docker compose -f deploy/local/compose.yml down` |
| Stop and **delete all data** and all logins | `docker compose -f deploy/local/compose.yml down --volumes` |

Without `down`, the containers start again together with Docker.

**The look of the login pages.** Keycloak reads this setting only at its first start. A stack that was made before the login pages had our look keeps the old one, with a dark picture and blue buttons, and works as before. For the new look, make the stack new: `down --volumes`, then `up -d` and `create-user.sh`. **This deletes its test vault, its documents and all logins.**

## Start on Windows with Docker Desktop

You need Docker Desktop with the WSL 2 engine, and Git for Windows. You install nothing else and change no setting. `ci/build.sh` uses programs for Linux, so it runs in a container here. Do all steps in Git Bash:

1. Get the code, in a folder that only you can read, and make the files of the first start:

```bash
git clone https://github.com/artyomsv/scrivener.git
cd scrivener
deploy/local/init.sh
```

2. Build the images. The first build needs about 7 minutes with 4 processors:

```bash
MSYS_NO_PATHCONV=1 docker run --rm --cpus 4 --memory 8g \
  -v "$(pwd -W)/.git:/source:ro" -v docvault-build:/work -v /var/run/docker.sock:/var/run/docker.sock \
  -e HOME=/work -e GRADLE_USER_HOME=/work/gradle \
  "$(awk '$1 == "python" { print $3 }' deploy/images.lock)" bash -euc '
    apt-get update -q
    apt-get install -q -y --no-install-recommends \
      curl docker-buildx docker-cli git jq libatomic1 unzip xz-utils
    git config --global --replace-all safe.directory "*"
    [ -d /work/scrivener ] || git clone -q file:///source /work/scrivener
    cd /work/scrivener
    git fetch -q origin HEAD
    git checkout -q --detach FETCH_HEAD
    export JAVA_HOME=$(dirname "$(dirname "$(ci/load-tool.sh jdk)")")
    export PATH="$(dirname "$(ci/load-tool.sh node)"):$PATH"
    ci/build.sh
  '
```

3. Start the stack and make a login:

```bash
docker compose -f deploy/local/compose.yml up -d
docker compose -f deploy/local/compose.yml ps --all
deploy/local/create-user.sh TEST-user-1
```

4. Add `deploy\local\secrets\tls\ca.crt` to the browser. The steps are below.
5. Open `https://app.localhost:8443` in this browser.

- The build takes the last commit of your folder, not changed files without a commit. After a `git pull`, do steps 2 and 3 again, without `create-user.sh`.
- The volume `docvault-build` keeps the code, the tools and the libraries, so the next build is shorter. `docker volume rm docvault-build` deletes it.
- The container of the build can use Docker, so it can do on this computer what you can do with Docker. It gets only the folder `.git`, not your secrets.
- Each `curl` for Windows also needs `--ssl-revoke-best-effort` beside `--cacert`, because our CA has no list of revoked certificates.

## Make a login

```bash
deploy/local/create-user.sh TEST-user-1
```

It shows a random password once. Nobody can show it again, and it is in no file and no log. At the first login, Keycloak shows a picture for an app that makes one-time codes. From then on, each login needs the password and a code.

Open `https://app.localhost:8443` and choose "Log in". After the first login you see "Set up your vault". To log out there, choose "Stop and continue later".

Keycloak has an admin console on `https://id.localhost:8444/admin/`, but no person has an account for it. `create-user.sh` uses the client `docvault-setup` with the secret `secrets/keycloak_admin`. Keycloak reads this secret, the secrets `oidc_*` and the realm only at its first start, when its database is empty. If you delete one of these files, delete the volumes too.

The password of the superuser is set at the first start. If you delete `secrets/db_superuser`, delete the volume too. For the password of another database role, delete its file, then run `init.sh` and `up` again: `db-init` sets the new one.

The corpus key is different: a new one makes all old signatures invalid, except when the old public key stays in the configuration ([part 09, section 12.2](../../docs/spec/09-build-deploy-operate.md#122-secrets)).

The S3 keys are read at each start. After a change of `secrets/s3_app` or `secrets/s3_admin`, restart the container `s3`. After a change of `secrets/s3_app`, restart `vault-service` too. If Compose says that a file in `secrets/` is missing, run `init.sh` again.

## Backup

The job `backup` runs only when you start it. It sends a locked dump of `docvault` and one of `keycloak` into the bucket `backup` of the local S3 storage. Then it copies the new objects of `vault` and `corpus` there, and the delete list into the bucket `backup-control`. So this is a trial of the job and no real backup: it lies on the same disk.

Make a key pair once, after `ci/build.sh`, in a folder outside the repository. Then copy only the public key, the text that starts with `age1`. `REPOSITORY` is the folder of this repository:

```bash
(umask 077 && docker run --rm --log-driver none --network none ops-tools:local age-keygen >TEST-backup-key)
grep -o 'age1.*' TEST-backup-key >"$REPOSITORY/deploy/local/secrets/backup_recipient"
docker compose -f "$REPOSITORY/deploy/local/compose.yml" run --rm backup
```

It prints the ID of the run, the hashes, how many objects the copy had, and how many of them are gone on the live side. If more than 20% are gone, it moves nothing and ends with `too_many_gone`. Then it reads the dumps back, deletes what is older than 34 days, and writes `ops/backup-status.json` into the bucket `control`. Without the file `TEST-backup-key` nobody can open the dumps.

For an extra dump, put `/ops/backup.sh request` at the end of the last command. It makes one only if the app asked for it.

## Access log

The job `log-clean` deletes the lines of the access log that are older than 12 months. It runs only when you start it. A stack that somebody uses for a longer time needs it once a day:

```bash
docker compose -f "$REPOSITORY/deploy/local/compose.yml" run --rm log-clean
```

It prints how many lines it deleted. The time of 12 months stands in the database, so the job has no setting for it.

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
