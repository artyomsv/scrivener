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

**What happens without step 4:** people can log in, but Keycloak answers 401 when the app deletes a login. So the deletion of an account does not end.

## 2. Way back

Stop Keycloak, restore its database from the backup of step 1, and start the old version. All that changed at Keycloak after this backup is lost: new logins, new passwords and new second factors. A login that was deleted after it comes back, so delete it again. The page for the restore is R03. It does not exist yet, and nobody has tried this way.
