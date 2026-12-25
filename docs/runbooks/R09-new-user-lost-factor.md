# R09: New user, lost second factor

Checked: 25 December 2026. Rules: [part 09, section 11](../spec/09-build-deploy-operate.md#11-keycloak-realm). **Nobody has tried sections 2 to 5 on a running stack yet.** CI makes a login with `create-user.sh` on each run of `ci/test-stack.sh`.

> **Never ask a user for the vault code or the recovery key.** Not by phone, not by mail, not "only the first letters", not for a test. You cannot use them for anything here. If a user sends one, do not store it. Tell the user to replace it in the app at once.
>
> **A reset of the login never opens a vault.** The login and the vault have different keys. After a reset, the user still needs the vault code or the recovery key. If both are lost, nobody can open the vault, and you cannot help. Say this clearly.

This page is public. Keep names and contacts of users outside the repository.

## 1. New user on the local stack

The stack must run ([local stack](../../deploy/local/README.md)).

```bash
deploy/local/create-user.sh TEST-user-1
```

- The name has 3 to 64 letters, digits, dots, `-` or `_`. `409` means: the name exists already.
- The password is shown once and is in no file. At the first login, Keycloak shows a picture for the app with the one-time codes.

## 2. New user in another stage

`create-user.sh` works only with the local stack. In other stages, use the admin console of Keycloak. It is not reachable from the internet. The way to it comes with the owner system ([E30-26](https://github.com/artyomsv/scrivener/issues/669)); access for a limited time comes with [E31-19](https://github.com/artyomsv/scrivener/issues/691).

You need an own account for the console, with a second factor. The repository has no command that makes the first one yet. Do not use the client `docvault-setup` for daily work.

1. Check that this person may have an account, and how you can reach this person safely. Write the contact into the list outside the repository.
2. Realm `docvault` > Users > Add user. Only a user name, no email: the MVP does not use it. The name is readable for the operator and in backups, so do not take more of the real name than needed.
3. Leave "Configure OTP" in the required actions. Without it, the login demands the second factor too.
4. Credentials > Set password: a random one, "Temporary" on. Then the user must choose an own one at the first login.
5. Give **no role**. A normal user needs none. `operator` and `corpus-editor` are for people with this task.
6. Give the name and the password in two different ways, for example one in person. Until the first login, a person who has both can set up the second factor and take the account. So ask the user to log in on the same day.
7. Ask if the login worked. If somebody else was first, go to section 4.

The user then makes the vault alone, in the app. You never see the vault code or the recovery key.

## 3. Lost second factor or password

A caller who "lost the phone" is also the usual trick of a thief. After the reset, **the first person with the password sets up the new second factor.**

1. Check who asks. Call back with the contact from your list, never with a number or an address from the request. Do not accept knowledge of tax data as a proof, and do not ask for it.
2. Is the phone stolen, or is the password app on it? Then also do section 4 first.
3. In the console: Users > the user > Credentials.

| Lost | Do |
|---|---|
| Second factor | Delete the entry of the one-time code. **Also** "Reset password" with "Temporary" on, if anybody else may know the password |
| Password | "Reset password", random, "Temporary" on. The second factor stays |
| Both | Both steps |

4. Tab Sessions > "Sign out all active sessions".
5. Give the new password as in section 2, step 6. At the next login, Keycloak asks for a new second factor.
6. Write down who, when, why and how you checked. This note is outside the repository.

**Never delete a login to make it new.** The new login gets another ID (`sub`), and the vault finds no owner. Then the documents are out of reach. The same is true for a new realm.

On the local stack there is no command for a reset, and no person has an account for the console. With `TEST-` data, make a second login with another name. It has no vault of the first one.

## 4. Somebody else uses the login

1. Users > the user > switch "Enabled" off.
2. Tab Sessions > "Sign out all active sessions". An access token still lives for up to 5 minutes. An open vault ends after 60 minutes at the latest (L02).
3. Reach the user by the contact of your list.
4. Do section 3 with both steps. Then switch "Enabled" on again.
5. Ask the user to look at the access log in the app, and to replace the vault code if somebody may have seen it. Later: the page of the access log ([E13-17](https://github.com/artyomsv/scrivener/issues/299)).
6. Ask the user to look for a planned deletion of the account in the app. A thief with the login alone can start one. It waits 7 days (L07), and the user can cancel it in this time. So do steps 3 to 5 at once.
7. Did somebody see data? Then [R06](R06-leak-alarm-breach.md), section 4.

## 5. What you can and cannot do for the user

| The user says | Answer |
|---|---|
| "I lost the second factor" or "the password" | Section 3 |
| "I lost the vault code" | Unlock with the recovery key, then make a new vault code in the app |
| "I lost the recovery key" | Unlock with the vault code, then make a new recovery key in the app |
| "I lost both" | Nobody can open this vault. There is no second way. The user can delete the account, which waits 7 days (L07), and then gets a new one with an empty vault (section 2) |
| "Delete my account" | The user does it in the app. Without a login: R05. Later ([E30-04](https://github.com/artyomsv/scrivener/issues/638)) |

The names of the buttons are from the [Keycloak guide](https://www.keycloak.org/docs/latest/server_admin/index.html), read on 25 December 2026.
