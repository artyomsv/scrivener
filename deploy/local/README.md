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
- `.env` also has the names of two buckets and of the volume of PostgreSQL. Only a restore changes them. When `compose.yml` says that one of these three lines is missing, add it by hand, as the message says. **After a restore, never delete `.env`:** a new one has the old names again, and the old data would start. Change only the line that is wrong.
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

2. Build the images. The first build needs about 10 minutes with 4 processors. Lines with "WARN" are no problem:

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
docker compose -f deploy/local/compose.yml up -d --wait
deploy/local/create-user.sh TEST-user-1
```

4. Open the app in a Chrome window with its own settings. Your normal Chrome and Windows stay unchanged. Use this block each time:

```bash
key() { openssl x509 -in "deploy/local/secrets/tls/$1.crt" -pubkey -noout | openssl pkey -pubin -outform der | openssl dgst -sha256 -binary | openssl base64; }
MSYS_NO_PATHCONV=1 "/c/Program Files/Google/Chrome/Application/chrome.exe" --no-first-run --start-maximized \
  --user-data-dir="$(cygpath -w ~/scrivener-browser)" \
  --ignore-certificate-errors-spki-list="$(key web),$(key keycloak)" \
  https://app.localhost:8443 &
```

You see the welcome page with the button "Log in". The next steps are in "Make a login" below.

- Keep `MSYS_NO_PATHCONV=1`. A key can begin with `/`. Without this setting, Git Bash changes such a key into a path of Windows, and Chrome shows a certificate warning.
- Chrome says "You are using an unsupported command-line flag". This is right: the window accepts exactly the keys of our two certificates. Use it only for this app.
- This window does not have your password app. Copy the password and the codes by hand.
- Close the window and delete the folder `scrivener-browser` in your home folder when you no longer need it.
- For another browser, add `deploy\local\secrets\tls\ca.crt` to it instead. The steps are in "Add the CA to the browser" below.
- If `up` says "unhealthy", run it once more.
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

What a person can take for a fault, and what is right:

| You see | It means |
|---|---|
| A dark login page with the name "DOCVAULT" | This stack was made before the login pages had our look. See "The look of the login pages" above |
| "Set up the one-time code" | Scan the picture with an app for one-time codes, then type its code below. The name of the phone can stay empty |
| "The operator has not named the country yet." | Right on your own computer |
| "Home" with "This page is not ready yet.", and "Vault open" at the lower left | The set-up worked. The other pages come later |
| Only a picture of a lock, and not "Lock now" | The window is small. The picture is the same button |
| "Too many tries" | Wait 10 minutes. Until then, the right code does not work either |
| `409` from `create-user.sh` | The name exists. Take another one, for example `TEST-user-2` |
| You lost the password | Make another login, for example `TEST-user-2`. It has its own empty vault |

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

It prints the ID of the run, the hashes, how many objects the copy had, and how many of them are gone on the live side. If more than 20% and more than 10 objects are gone, it moves and deletes nothing and ends with `too_many_gone`, in each run until you have looked and signed ([what to do](../../docs/runbooks/R02-backup-failed.md)). Then it reads the dumps back, deletes what is older than 34 days, and writes `ops/backup-status.json` into the bucket `control`. Without the file `TEST-backup-key` nobody can open the dumps.

For an extra dump, put `/ops/backup.sh request` at the end of the last command. It makes one only if the app asked for it.

**Restore:** [runbook R03](../../docs/runbooks/R03-restore.md) has all steps. Try it once before you need it.

## A newer Keycloak

A stack that you keep needs one command after the step from Keycloak 26.7.0 to 26.8.4: [runbook R10](../../docs/runbooks/R10-update.md). A new stack needs nothing.

## Access log

The job `log-clean` deletes the lines of the access log that are older than 12 months. It runs only when you start it. A stack that somebody uses for a longer time needs it once a day:

```bash
docker compose -f "$REPOSITORY/deploy/local/compose.yml" run --rm log-clean
```

It prints how many lines it deleted. The time of 12 months stands in the database, so the job has no setting for it.

## Virus signatures

The job `signatures` loads the virus signatures of ClamAV, about 113 MB. It then asks for new ones once a day. A plain `up` does not start it, because nothing uses the signatures yet:

```bash
docker compose -f deploy/local/compose.yml --profile sandbox up -d signatures
docker compose -f deploy/local/compose.yml logs signatures
```

| Line in the log | Meaning |
|---|---|
| `new_set` | Good. The date is the one of the newest signatures |
| `unchanged` | No newer files came. With a date of today or yesterday this is good. With an older date it can also mean "too many requests": only the date shows it |
| `WARNING signatures_old`, `ERROR signatures_old` | The set is 3 or 6 days old. From 7 days on it is no longer used |
| `ERROR load_failed`, `load_too_long` | No connection, more than 30 minutes, or the servers refused. The old set stays. The job tries again after 4 hours |
| `ERROR file_damaged`, `file_missing`, `date_wrong`, `older_than_before` | The new files are not good. The old set stays |

Do not start the job again and again: the servers block an address that asks too often.

## Add the CA to the browser

Do this by hand, before you open the app the first time. The own Chrome window for Windows (above) does not need it. Add only `ca.crt`, never `ca.key`.

| System | Steps |
|---|---|
| Windows (Chrome, Edge) | Double-click `ca.crt` > Install Certificate > Current User > "Trusted Root Certification Authorities" |
| macOS (Chrome, Safari) | Open `ca.crt` in Keychain Access, keychain "login" > double-click the entry > Trust > "Always Trust" |
| Linux (Chrome) | Settings > Privacy and security > Security > Manage certificates > add `ca.crt` as a trusted authority |
| Firefox | Settings > Privacy & Security > Certificates > View Certificates > Authorities > Import > "Trust this CA to identify websites" |

The entry is named "Local CA, only for localhost names". Remove it when you no longer use the stack.

**Never click a certificate warning away.** A false website could take your vault code. If a warning comes, add the CA first. In the own Chrome window, close it and run its block again.
