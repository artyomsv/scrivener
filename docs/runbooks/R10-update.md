# R10: Update and way back

Checked: 27 December 2026. Rules: [part 09, section 11](../spec/09-build-deploy-operate.md#11-keycloak-realm). This page has only the update of Keycloak. The update of our own services comes with the first release.

`ci/test-keycloak-update.sh` does section 1 on the local stack with a `TEST-` user: from Keycloak 26.7.0 to the version of `deploy/images.lock`. **Nobody has done it on another stage yet.**

## 1. A newer Keycloak

> **There is no way back without a restore.** The new version changes its database at the first start. So make the backup first.

1. Make a backup of both databases. On the local stack: [Backup](../../deploy/local/README.md#backup).
2. Read the changelog between the two versions. It names each step by hand.
3. Start the new version. On the local stack, from the folder of the repository:

```bash
docker compose -f deploy/local/compose.yml up -d keycloak
```

4. **Only from a version before 26.8.2:** give `docvault-accounts` its new scope. Keycloak keeps a realm that exists, so it does not read the scope from the realm file. On the local stack:

```bash
MSYS_NO_PATHCONV=1 docker compose -f deploy/local/compose.yml exec -T keycloak \
  java -Xmx128m /docvault/keycloak/LocalClient.java give-scope
```

It prints nothing when it worked. A second start changes nothing. In another stage, use the admin console: realm `docvault` > Clients > `docvault-accounts` > Client scopes > Add client scope: `kc-admin-api` > Add as "Default".

5. Log in with a normal account. The password and the second factor are the same as before.

**What happens without step 4:** people can log in, but Keycloak answers 401 when the app deletes a login. So the deletion of an account does not end. With the flag `account-deletion` on, the log says it once a day: section 3.

## 2. Way back

Stop Keycloak, restore its database from the backup of step 1, and start the old version. All that changed at Keycloak after this backup is lost: new logins, new passwords and new second factors. A login that was deleted after it comes back, so delete it again. The page for the restore is R03. It does not exist yet, and nobody has tried this way.

## 3. The log has `accounts_scope_missing`

The client `docvault-accounts` has no scope `kc-admin-api`. All else works, but no login can be deleted, so each account deletion waits. Mostly step 4 of section 1 was left out.

1. Do step 4 of section 1.
2. Restart the service, or wait a day. It asks at its start and then once a day. **A restart closes all open vaults: people must type the vault code again.** When no new line `accounts_scope_missing` and no `accounts_scope_not_checked` comes in the first minute after the restart, the scope is there. **This is true only while the flag `account-deletion` is on.** With the flag off, the service asks nothing and writes no line: a silent log is then no proof.

**`accounts_scope_not_checked` is another line.** It says nothing about the scope: the service got no token. Its `failureCode` is in the table of [part 09, section 11.1](../spec/09-build-deploy-operate.md#111-clients). With `unreachable`, look if Keycloak runs, then restart the service or wait a day. A start of all parts at the same time often gives this line once, because Keycloak needs longer.
