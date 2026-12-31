# 08 User interface

Status: design phase, 23.12.2026. No code exists. Numbers with (T) are targets that we propose. They are not measured. "Not verified" marks a fact that nobody tested.

This part owns pages, flows, components, texts, formats, keyboard, small screens, client state, lock behaviour in the browser and translation files. Names, paths, states, codes and limits come from [README.md](README.md) and are only used here. API bodies are in [03-api.md](03-api.md). Key formats are in [01-keys-and-sessions.md](01-keys-and-sessions.md).

**For designers:** draw from sections 7 to 14. Each page sheet lists the content, the actions and all states. Section 6 lists the states that every page shares. Colours, fonts and sizes come from the [brand book](../../design/brand/BRAND.md) (D17). This file uses only token names. All sample content in a mock-up uses `TEST-` names, CHF 0.00 or 0.01, and dates 1970-01-01.

Contents: 1 Principles. 2 Folders and rules. 3 Client state, requests, polling. 4 Lock in the browser. 5 Unlock secrets in the browser. 6 Shell, layout and common states. 7 Start and keys (P01 to P03). 8 Home and documents (P04 to P08). 9 Years and return (P09 to P15). 10 Analyst and questions (P16 to P18). 11 Sources and activity (P19 to P21). 12 Settings (P22 to P27). 13 Administration and public pages (P28 to P32). 14 Dialogs and error screens. 15 Components. 16 Forms. 17 Languages and formats. 18 Error texts. 19 Accessibility. 20 Performance budgets. 21 Browser security. 22 Reuse. 23 Trace. 24 Open points. 25 Build slices.

---

## 1. Principles

1. **One clear next step.** Each page has at most one primary button.
2. **A person checks, a machine reads.** Content made by a machine is always marked with an icon and a word. Colour alone never carries a meaning.
3. **Unknown is not zero.** A missing value shows `—`. The app never shows `0`, `0.00` or an empty cell for a value that it does not know.
4. **Login is not unlock.** The pages say "Log in" for Keycloak and "Unlock" for the vault, and never mix them.
5. **Say the limit before the work.** Upload limits, AI cost and time limits are visible before the user starts.
6. **Nothing private outside the page.** Not in the URL, title, history state, browser storage, console or HTTP cache (NFR-67).
7. **No claim that is not true.** Security texts come only from [architecture.md, 4.2](../architecture.md). The UI never says "zero knowledge", "end-to-end encrypted" or "certified".
8. **No measured state, no display.** A status is shown only if the app knows it. After a failed poll, the page says how old the state is.

---

## 2. Folders and rules

### 2.1 Folders

```text
ui/
  index.html              no inline script, no inline style
  components.html         start of the internal component page (15.2)
  public/theme.js         sets data-theme and lang before the first paint
  public/licences/        licence texts of the fonts
  src/
    app/                  start, router, guards, shell, error boundaries, flags
      componentPage/      samples of all components, not in the production build
    session/              app state, timers, lock, unlock, recovery key, memory store
    api/                  apiFetch, upload, generated types, query keys, polling
    design/
      tokens.css          a copy of design/brand/tokens.css, light and dark
      pairs.ts            pairs of colours for the contrast test
      fonts/ icons/       own files: WOFF2 and SVG
      primitives/         Button, TextField, Dialog, Table ...
      forms/              useRecordForm, RecordForm ... props only, no fetch
      domain/             ValueState, MoneyText, PageViewer ... props only, no fetch
    i18n/                 set-up, formatters, locales/en, locales/de
    features/
      setup/ home/ documents/ review/ split/ search/ years/ analyst/
      questions/ sources/ activity/ settings/ admin/
    packs/
      registry.ts
      ch-zh-tax/          texts in both languages, optional return page
    test/                 render helper, fake API, TEST- samples
```

### 2.2 Dependency rules (a linter checks them)

| Folder              | May import                                                              | Must not                              |
| ------------------- | ----------------------------------------------------------------------- | ------------------------------------- |
| `design`            | `i18n`                                                                  | `api`, `session`, `features`, `packs` |
| `i18n`              | nothing of ours                                                         | all others                            |
| `api`               | `session` only through the interface `SessionPort` that `app` passes in | `features`                            |
| `session`           | `api`, `design`, `i18n`                                                 | `features`, `packs`                   |
| `features/<name>`   | `api`, `session`, `design`, `i18n`, `packs/registry.ts`                 | another feature, a file inside a pack |
| `packs/<id>`        | `api`, `design`, `i18n`                                                 | `features`, `session`                 |
| `packs/registry.ts` | `packs/<id>`, `api`, `design`, `i18n`                                   | `features`, `session`                 |
| `app`               | all, but a pack only through `packs/registry.ts`                        | a file inside a pack                  |
| `test`              | all, but a pack only through `packs/registry.ts`                        | -                                     |

- The rules are in `ui/eslint.config.js` and `ui/lint/`. `ui/lint/rules.test.ts` holds one planted fault per rule; the fault for the rule that needs types is in `ci/test-npm-projects.sh`. Code in `src` is only `.ts` and `.tsx`, because the rules read no other file. A comment cannot switch a rule off.
- Only test files import `test`.
- No tax word (README 3, rule 3) in the code, the paths and the text keys of `src`, except in `packs`. The texts of the translation files may use one, for example "Working paper, not a tax form". `ui/lint/coreWords.test.ts` checks this.
- A type with the name of an API record is only in `api/generated.ts`. Exception: `i18n/language.ts`, because `i18n` imports nothing; a test compares both types.
- Only `api` calls `fetch` or `XMLHttpRequest`.
- Only `session` handles the unlock secret and the unlock key. The components that show or read the recovery key are therefore in `session`, not in `features`.
- A component that two features need goes to `design/domain`. It gets data through props.
- Forbidden everywhere: `dangerouslySetInnerHTML`, `eval`, `new Function`, `localStorage` outside `app/preferences.ts` (`public/theme.js` only reads it), `sessionStorage` outside `session/returnPath.ts`, `console.*`, `innerHTML` and its relatives, `indexedDB`, `caches`, cookies, `WebSocket`, `EventSource`, `sendBeacon`, `style` and `script` elements, a fixed text in a component, inline `style` outside `design`.

### 2.3 Routing

`createBrowserRouter` of React Router with the paths P01 to P32 of [README, section 15](README.md#15-ui-pages). Each route has this handle:

```ts
export interface RouteHandle {
  pageId: string; // 'P06'
  titleKey: string; // 'page.document.title', never content
  needs: "A" | "L" | "S" | "V" | "CE" | "OP";
  nav?:
    | "home"
    | "documents"
    | "search"
    | "years"
    | "analyst"
    | "questions"
    | "sources"
    | "activity"
    | "settings"
    | "admin";
}
```

Rules:

- `/years/compare` (P15) is a static path and wins over `/years/:periodId`. A test proves it.
- A path parameter that is not a lower-case UUID shows P32 without a request.
- Query parameters that are permitted: `page` (number) and `sort` (a name from a fixed list). Filters, search text, names, years and amounts never go into the URL.
- `history.state` holds nothing of ours. Browsers can write it to disk for a session restore.
- A path with another form (a coded letter, capital letters, a `/` at the end) also shows P32. A path that nobody can decode is replaced by `/not-found` before the router reads it, because the router would write it to the console.
- On each route change: focus goes to the page heading (`h1`, `tabindex="-1"`), scroll goes to the top (Back restores the old place), and the title is `<page name> - <app.name>`.

**Guard.** One component `RequireState` compares `needs` with `appState`:

```mermaid
flowchart TD
  A[Route opens] --> C{needs A?}
  C -- yes --> P[Show page]
  C -- no --> B{"GET /api/me known?"}
  B -- no --> W[Start screen, no page content]
  B -- yes --> D{Logged in?}
  D -- no --> P01["P01 /welcome"]
  D -- yes --> K{"CLOSING, and the page does not stay open?"}
  K -- yes --> P27["P27 /settings/account"]
  K -- no --> R{needs CE or OP?}
  R -- yes, role is there --> P
  R -- yes, role is missing --> E404[Page not found]
  R -- no --> S{appState}
  S -- NO_VAULT or SETUP, page needs S or V --> P02["P02 /setup"]
  S -- LOCKED, page needs V or is P02 --> P03["P03 /unlock"]
  S -- enough --> P
```

- In `CLOSING`, the pages P21, P22, P24, P25, P27 and P31 stay open. All others go to P27. P24 shows only the notice about the closing account and no list: all vault sessions have ended with the account, and its paths answer `account_closing` ([03](03-api.md), section 2).
- An unknown state of a newer service opens no page: screen X4.
- The guard only shows the page that helps. It replaces no check of the service.
- A user with a role but no vault can use the admin pages. P02 shows a link to them.
- When the vault is ready, the set-up never starts again: P02 opens P03 in `LOCKED` and the home page in `OPEN`.
- A missing role shows "Page not found", not "Forbidden".
- **Return path.** Before a jump to `/welcome` or `/unlock`, `session/returnPath.ts` stores the wanted path in `sessionStorage` (key `docvault.return`). It is read once and deleted. It is used only if it matches a known route pattern with UUIDs. Anything else is ignored. The home page is not stored. A logout deletes the path. When a login ends by itself, the path stays in this tab, also when the next login is one of another person: then it can hold the ID of a record of the person before. The service answers 404 for it. After the login the service always opens `/`; there the app takes the return path, and the guard decides again for this page.
- **Reason for the welcome page.** The same file stores why the user comes to P01, because a logout is a page load by way of Keycloak: `LOGIN_ENDED`, `LOGGED_OUT` or `ACCOUNT_DELETED` (key `docvault.reason`). P01 reads it once and deletes it. Any other text is ignored. The reason is never in the address: else a foreign link could say "Your account is deleted."
- **Reason for the unlock page.** The button "Lock now" of the error screen X4, and of X5 for the missing shell (section 2.4), loads the app again, so the same file stores why the vault is locked: `USER_LOCK` or `IDLE` (key `docvault.lock`). P03 reads it once and deletes it. Any other text is ignored.
- **Focus.** At a change of the page, the heading gets the focus. On P03 the field for the vault code gets it, also on the first page, because it is the one task of the page.

### 2.4 Code splitting

Each row is one lazy chunk. A chunk that is not needed is not loaded.

| Chunk                   | Content                                                                                                                                                                                                          |
| ----------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `start`                 | `app`, `api`, base primitives, P01, P04, P32, error screens, what watches and does the lock, and the texts of one language without those of the rows that name their own texts                                   |
| `shellParts`            | What stands around a page for a person who is logged in: the navigation, the lock state button with its menu, "Lock everywhere" and `D-LOCK-WARNING`. Always loaded before the first page of this person (below) |
| `unlock`                | P03, the forms for the vault code and the recovery key. The form for the vault code is also a step of `D-LOCK-WARNING`. Its texts have an own chunk for each language                                            |
| `QrScanner`             | The camera and the library that reads the QR code. Only a press loads it                                                                                                                                         |
| `setup`                 | P02, QR code, print sheet. Its texts have an own chunk for each language, and it also loads the texts of `unlock`                                                                                                |
| `documents`             | P05, upload panel                                                                                                                                                                                                |
| `review`                | P06, P07, `PageViewer`                                                                                                                                                                                           |
| `search`                | P08                                                                                                                                                                                                              |
| `years`                 | P09, P10, P11, P13, P14, P15                                                                                                                                                                                     |
| `return`                | P12, or the return page of the pack                                                                                                                                                                              |
| `analyst`               | P16, P17, P18                                                                                                                                                                                                    |
| `sources`               | P19, P20, P31                                                                                                                                                                                                    |
| `settings`              | P21 to P27. The texts of the settings frame and of P23 have an own chunk for each language                                                                                                                       |
| `admin`                 | P28 to P30. Loaded only with a role                                                                                                                                                                              |
| `pack-ch-zh-tax-<lang>` | Texts of the pack                                                                                                                                                                                                |

P04 is in `start`, because it is the first page after each unlock. When a chunk cannot be loaded (for example after an update of the app), the route boundary shows "A new version is available" with the button "Load again". It reloads once. It never reloads by itself, because unsaved input would be lost.

The files of a chunk load at the same time, each program with `import()` and not with `<link rel="modulepreload">`: WebKit writes a warning to the console when nobody has used such a link a few seconds after the load of the page, and a person can open a chunk at any time.

**The shell comes before the first page.** A person without a login needs none of `shellParts`, so it is not in `start`. When the first page needs a login, `app/main.tsx` asks for it as soon as the texts of the language are there. It asks `GET /api/me` even before the texts. As soon as the guard has chosen the page, `AppLayout` also asks for the file of this page, so the two files come at the same time and not one after the other. Two first pages of a logged-in person were measured on 31.12.2026, as a slow phone on three machines, against the shell in `start`: `/activity` with an open vault comes 3 to 9 ms later (of about 520 ms), and `/unlock` 0 to 6 ms later (of about 830 ms). The other pages of this person were not measured. `/welcome` comes 27 to 29 ms earlier. A browser without the needed functions (X6) asks for nothing of this. `AppLayout` asks for the file before each later page. No page of a logged-in person shows before it is there: until then the page says that it loads, and it has no button of the vault. The header is the one of section 6.2: on P02 it already has the language and the link to P31, and it stays when the file comes. So "Lock now", "Lock everywhere" and the warning never wait for a file when somebody needs them, and nobody has typed anything yet when the file is missing. A file that is not complete 30 s (T) after it was asked for counts as missing, also when its data still comes on a very slow line. Then the boundary of the root shows X5, here with "Lock now" too. It stays until "Load again", also when the file comes later. The button is there in each state: the state that the page knows can be old, or the server did not answer the last lock call. The lock at the end time, the lock of the other tabs and the lock call are in `start`. P01, P31 and P32 do not ask for the file as long as nobody is logged in, also not when P32 stands for an address with a wrong ID.

### 2.5 Error boundaries

| Level | Catches                                                       | Shows                                                                      |
| ----- | ------------------------------------------------------------- | -------------------------------------------------------------------------- |
| Root  | Error in the shell                                            | Screen X4 (section 14.7) with "Load again" and "Lock now"                  |
| Route | Error in one page                                             | The shell stays. "This page cannot be shown." Buttons: "Try again", "Home" |
| Panel | Error in one part: page viewer, values, answer, one home card | The other parts stay. "This part cannot be shown." Button: "Try again"     |

`createRoot` gets its own `onCaughtError`, `onUncaughtError` and `onRecoverableError`. They write nothing to the console, because an error message can hold content. They keep only the error class name and the page ID in memory for the part "Details" of screen X4. A boundary keeps the class name and the request ID, never the error itself.

A page of its own chunk is loaded with `lazyPage` (`app/errors/missingFile.ts`). So a boundary knows a missing file from another error, and shows X5.

### 2.6 Feature flags

The list of flags `docvault.features.<name>` comes from `GET /api/public-config` (see [09](09-build-deploy-operate.md)). `app/flags.ts` joins each flag with a page or a button. A page that is off is not in the navigation, and its path shows P32. P02 is the one exception (section 7). The flag `account-deletion` hides only the button "Delete my account" of P27 and not the page, because a person can cancel only there. A flag never turns off a security rule.

---

## 3. Client state, requests, polling

### 3.1 Where state lives

| State                                                             | Place                                                                              | Cleared at lock                    |
| ----------------------------------------------------------------- | ---------------------------------------------------------------------------------- | ---------------------------------- |
| App state, roles, end times                                       | `session` store                                                                    | set to `LOCKED`                    |
| Opened vault data                                                 | TanStack Query, keys that start with `open`                                        | yes                                |
| Data that needs only the login (jobs, consents, sources, account) | TanStack Query, keys that start with `login`                                       | no                                 |
| Page images                                                       | `ImageStore` in `api`: `blob:` URLs, max 12 full pages (T)                         | yes, `revokeObjectURL`             |
| Filters, search text, selected documents, places to mark          | `session/memoryStore.ts`                                                           | yes                                |
| Form input                                                        | Component state                                                                    | yes, the page is removed           |
| Theme, language, width of split panes                             | `localStorage`, keys `docvault.theme`, `docvault.lang`, `docvault.layout`          | no                                 |
| Files that wait to be sent                                        | `session/pendingFiles.ts`: `File` objects of the device of the user, no vault data | no, but only their number is shown |
| Return path, reason for the welcome page                          | `sessionStorage`                                                                   | no                                 |

There is no global state library. `session` uses `useSyncExternalStore`.

### 3.2 Query keys

```ts
export const keys = {
  open: ["open"] as const,
  document: (id: string) => ["open", "document", id] as const,
  values: (id: string) => ["open", "value_set", id] as const,
  documentList: (q: DocumentQuery) => ["open", "document", "list", q] as const,
  jobs: () => ["login", "job"] as const,
  consents: () => ["login", "consent"] as const,
};
```

The second part is the `kind` of `/api/changes`. So one notice can mark all queries of its kind as old. The table `READS` in `api/queryKeys.ts` has the start of the key for each path that a page reads. A test reads the endpoint table: each path with state V or V+F must use a key that starts with `open`. `/api/vault` needs only S, but its key starts with `open` too, because it holds names while the vault is open.

Defaults: `staleTime` 30 s (T), `gcTime` 5 min (T), no refetch on window focus (polling does this), `retry` only for GET with a network error or 503: 2 times, with the pause of `Retry-After`. Changes are never repeated automatically, only the two calls of an upload are (section 3.5). Each read passes `signal`.

### 3.3 `apiFetch`

```ts
export interface ApiError {
  status: number; // 0 = no connection
  code: string; // from README 11.2, or 'network'
  requestId?: string;
  retryAfterSeconds?: number;
  fields?: { name: string; code: string }[];
}

export type ApiPath = `/api/${string}`; // as in README 8: '/api/documents/{documentId}'

export type Method = "GET" | "POST" | "PUT" | "PATCH" | "DELETE";

export interface CallOptions<Name extends Method = Method> {
  method?: Name;
  ids?: Record<string, string | number>; // a value for each name in the path
  query?: Record<string, string | number | boolean>; // only the names of part 03, section 1
  json?: unknown;
  raw?: Uint8Array | Blob;
  signal?: AbortSignal;
  userAction: boolean; // no default: the caller must decide
  checkId?: string; // X-Docvault-Check
  idempotencyKey?: string; // needed for creating POST calls
}

export function apiFetch<Path extends ApiPath, Name extends Method = "GET">(
  path: Path,
  options: CallOptions<Name>,
): Promise<Answer<Path, Name>>;
```

A call names the path as the OpenAPI file writes it, with the IDs apart. So the generated types give each call the type of its answer from the path and the method (`api/answer.ts`). It is `unknown` as long as the server does not have this path.

Steps of each call:

1. Take the abort signal of the current open period (section 4) and join it with `signal`.
2. Set `X-Requested-With: JavaScript`. For POST, PUT, PATCH, DELETE also `X-Docvault-Request: 1`. If `userAction` is true, also `X-Docvault-Activity: user`.
3. Send with `cache: 'no-store'`, `credentials: 'same-origin'`, `redirect: 'error'`.
4. If the open period changed while the call ran, throw the answer away, also an error. The call ends with an `AbortError`.
5. On an error, read `application/problem+json`. Status 401 or 499, also with an empty body, becomes `login_required`. An answer that is not readable becomes `internal_error`. An error without a JSON body gets its code from the status (14.7).
6. Run the central reaction (3.4), then throw `ApiFault`: an `Error` with the fields of `ApiError` and the method. Its message is fixed and holds no text of the server.

An idempotency key is made once per form opening, not per click. So a double click or a repeat after a lost answer makes one record.

Types come from the OpenAPI file with `openapi-typescript` into `api/generated.ts`. CI fails if the file is old. Nobody writes an API type by hand (part 03, section 16). If an answer holds an unknown state or type, the UI shows the word "Unknown state" with the icon `help` and offers no action for it. An unknown state never looks like success.

### 3.4 Central reactions

| Code                                    | Reaction before the page sees the error                                                                                                                                                                               |
| --------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `login_required`                        | Clear all (section 4), send `logged-out` to the other tabs, go to `/welcome` with the message "Your login ended". No automatic redirect to Keycloak, so there is no loop                                              |
| `vault_locked`                          | Clear (section 4), go to `/unlock`. Never the login. P02 stays and reads the vault again: a code without a test cannot open the vault. Only the activity call is different: the page asks `/api/me` first (section 4) |
| `vault_setup_incomplete`                | Go to `/setup`                                                                                                                                                                                                        |
| `account_closing`                       | Go to `/settings/account`                                                                                                                                                                                             |
| `version_conflict`                      | Open `D-CONFLICT` if the page gives a comparison, else load the record again and show a notice                                                                                                                        |
| `consent_required`, `consent_outdated`  | Open `D-AI-CONSENT`                                                                                                                                                                                                   |
| `fresh_check_required`, `check_expired` | Nothing central: only the function that ran the action can run it again. It opens `D-FRESH-CHECK` again, once per action (section 14.2)                                                                               |
| all others                              | The page decides. Texts: section 18                                                                                                                                                                                   |

`app` and `session` register the handlers at the start (`registerReactions`). A page can register its own while it is there, for example with a comparison for `D-CONFLICT`. The newest one wins.

### 3.5 Uploads

`fetch` gives no progress for a request body. So `api/upload.ts` uses `XMLHttpRequest` for `PUT /api/uploads/{uploadId}/content`, with `Content-Type: application/octet-stream` and the `File` object as body. The answer, its errors and a lock are handled as in `apiFetch`. The browser streams the file; the page never reads the full file into memory.

`session/pendingFiles.ts` holds the queue:

1. Max 3 files run at the same time (L14). A file is announced shortly before its content goes, not when it is chosen, because an upload without its content lives only until L18.
2. Each file has its own `Idempotency-Key`. The same file chosen again gets a new one.
3. After `network` or `too_many_requests` the queue sends the same call again by itself: an announcement with the same key, a content for the same upload ID. The pauses are 1, 2, 4, 8, 16 and then 30 seconds (T), and never shorter than `Retry-After`. This has no end: the network can come back at any time.
   - `service_unavailable`, and `too_many_requests` with a `Retry-After` of more than 30 seconds: the same, but the pauses are 5, 10, 20, 40, 80, 160 and then 300 seconds (T), because each try can send the whole file for nothing. In the pause another file has the place. An unlock ends the pause and starts again with 5 seconds.
   - `size_mismatch`: the service also answers this when no byte came for 30 seconds. So the queue sends the file again, at most 3 times (T). Then the file is refused.
   - After each other error the file is refused and keeps its reason. It does not stop the other files.
4. `state_conflict` after a content can mean that the answer of an earlier try got lost. So the page reads `GET /api/uploads/{uploadId}`: each state but `RECEIVING` says that the file has arrived.
5. When the announcement is older than L18, the page reads the upload before it sends. If the file has not arrived, the page announces it again with a new key, because the service deletes the old upload.
6. The announcement has the time limit of 10 seconds (T) of a short call. The content has no limit for the whole call. It counts as lost when no byte moved for 2 minutes (T).
7. A file that changed or went away on the device looks like a lost connection to the page. So before a repeat after `network` or `size_mismatch` the page reads one byte of it. If this fails, the file is refused with `file_changed`. This code is only of the page. Its text: "The device cannot read this file any more. Choose it again." (de: "Das Gerät kann diese Datei nicht mehr lesen. Wählen Sie sie noch einmal.")
8. Only the first request of an import has `X-Docvault-Activity: user`, and only if it starts at once. A file that starts later, a repeat and the way on after an unlock have no such header.
9. All tabs have one login, so another person can log in and unlock in another tab. The queue keeps the `loginMark` (03, section 9) of the moment when the files were chosen, only in memory. After each lock and each unlock, also one of another tab, it asks `GET /api/me` before it sends anything. An answer counts for 5 seconds (T): a tab that slept can hear of another unlock only after its timers have run. So the page asks again before a later announcement, and also after the question about an old upload. On a slow line an answer can be too old when it comes: after 3 such answers (T) the file has the fault `network` of rule 3, so the page says that it is not sent yet. Another mark or no mark, on one side or on both, drops all files, also the refused ones. The upload panel then says, without a name and without a number: "Files were removed because the login changed." (de: "Dateien wurden entfernt, weil die Anmeldung gewechselt hat.") The text stays until the next choice of files or a logout. An answer from before the last unlock does not count. Without an answer nothing is sent, and the question comes again with the next try. Known limit until artyomsv/scrivener#1294: between this answer and the announcement, another tab can still change the login, because all tabs share the cookies.

### 3.6 Files and images

- **Page images:** `apiFetch` reads the image as a `Blob`, `ImageStore` makes a `blob:` URL. Not `<img src="/api/...">`: then the page could not set headers, see the error code or delete the image at lock.
- **Original file:** a download only, never shown in a tab. A PDF that opens at the origin of the app could run code there. The server must send `Content-Disposition: attachment` (see 03). The UI reads the answer as a `Blob` and saves it with the name of the document.
- **Export parts** can have 1 GB (L64). So they are a plain `<a download>` link to the path, and the browser writes them to disk. Before the click, the page calls `POST /api/vault/activity`, because a link cannot send the activity header.

### 3.7 Polling

One loop in `api/changes.ts` calls `GET /api/changes` by the rules of [README, section 12](README.md#12-changes-and-polling).

- `userAction` is false. Polling never keeps the vault open.
- The loop runs while the page knows a user. It does not run on `/welcome` with "Your login ended.": there the login counts as over, also while the logout of another tab still runs. A logout, in this tab or in another one, first stops the poll that runs and holds the loop, and only then the page of the logout opens. A poll that the page has stopped is no failure. If the page is still there after 20 seconds (T), the logout has failed, and the loop goes on, so the page still hears of a lock. The loop starts again without a cursor when `appState` changes, so after an unlock the page reads all its data again.
- For each item, the queries of this `kind` and ID become old. If the ID in the key can be the one of a parent (for example `value_set`), all queries of the `kind` become old. A read that is running may finish, then one more read follows. So fast notices do not cancel each read.
- `reset: true` marks all queries as old.
- The 3 seconds hold only while a page shows an active job: `QUEUED`, `STARTING`, `RUNNING` or `RESULT_STORED`.
- The end times are server times, also `loginEndsAt`. The browser compares them with the `Date` header of the same answer, not with its own clock. So a wrong clock on the device changes nothing. If somebody sets the clock back between two answers, the time that the page has run counts, so an end does not come too late while the device is awake. If the device sleeps and its clock is also set back before the next answer, the page can be late. The service still locks at its time. 5 seconds (T) before the end, the page asks `/api/me` once, because another tab can have moved it. At the end of the login it asks once more, 5 seconds before the warning of section 14.1: a fresh login in another tab gives the login a later end, and no poll tells it. While the vault is open, the page compares the times each second (T): a timer stands still while the device sleeps, and a tab that stays visible gets no event after it.
- A poll without an answer in 10 seconds (T) has failed. After a failure the pause is the longer one of the doubled pause and `Retry-After`.
- After 3 failed polls the shell shows the bar "No connection. The state is from 00:00." with "Try again". If the server answered the last one with an error, for example 429 or 500, the first sentence is "The app gets no new data now." The bar goes away after the next good answer.

---

## 4. Lock in the browser

FR-06, FR-15, NFR-67.

**Reasons to lock the page:** the user presses "Lock now"; a request gets `vault_locked` (the activity call asks `/api/me` first, see below); a poll or `/api/me` shows `appState` that is not `OPEN`; the end time of the local timer is reached (one exception: a new unlock, see below); another tab sends `locked`; a hidden tab becomes visible or the page comes back from the back/forward cache (`pageshow` with `persisted`) and the end time is over.

**`lockPage(reason)`, in this order, in one synchronous step up to 6:**

1. Abort the signal of the open period and raise its number. Late answers are thrown away.
2. Abort running uploads. The files that were not sent stay in `pendingFiles`, without a name on the screen.
3. Reset and remove all queries with the key `open` (without the reset, a page that stays keeps its last data), and clear the mutation cache.
4. Revoke all `blob:` URLs. Clear the memory store, the toasts and the texts for a screen reader.
5. Set the session store to `LOCKED`. The shell removes the page and all dialogs at once (`flushSync`). This comes after the steps 1 to 4: the locked page can ask for something while it is drawn (for example P03 for `/api/public-config` and P23 for `/api/vault`). That call belongs to the new period, and no step may stop it. **Each step runs, also when one before it fails:** the page is always removed, and the other tabs always hear of the lock. The app keeps only the class name of such a fault, and only in memory. No screen shows it.
6. Send `{ "type": "locked" }` on the `BroadcastChannel` `docvault`. Not at the end time of the local timer: another tab can know a later end, so each tab decides for itself. It then asks `/api/me`, and if the vault is still open, the lock of the page ends. A message `locked` that comes in the meantime wins: then the lock stays. If this one question fails, the page stays locked until an unlock, also when a later poll says `OPEN`. That is safe, and the page says "Not sure if locked".
7. If the page needs V: go to `/unlock` with `replace`. If the page needs only L or S (for example P21), it stays.

For "Lock now", the page is cleared first. Then `POST /api/vault/lock` is sent. Until the answer, the page says that the server is locking the vault. "You locked your vault." comes only after the 204. The call has a time limit of 10 seconds (T). If it fails, the unlock page shows: "This page is empty, but the server did not answer. The vault can stay open until 00:00." with "Try again". After an answer with an error, the first sentence is "This page is empty, but the server answered with an error." The word "Locked" stands nowhere then, in no tab (section 6.2): a tab that another tab has locked says "Not sure if locked" until the service says that the vault is not open, also with "Try again". After that answer the lock is sure until the next unlock, also while the page asks again. After a message `locked`, a tab names the idle time as the reason only if its own end time is over: the person can have locked in the last second. The bar for it comes only when the doubt lasts for 1 second (T): normally `/api/me` answers before, and a screen reader reads the bar at once. If the tab that locks is closed before the answer, the other tabs say this until the next poll. The time is the nearer one of `totalEndsAt` and the idle time from now (L01, `idleSeconds` of `/api/public-config`), by the clock of the server (section 3.7). It is not `idleEndsAt`: the value in the page can be old, and then the text would name a time that is too early. If the page does not know `totalEndsAt`, the text says "until its time is over". For "Lock everywhere" the text names no time, because another device can stay open for longer: "Vaults can stay open, also on other devices."

A page that stays (for example P23) reads no path with the key `open` until `/api/me` no longer says `OPEN` or until an unlock: before the lock call is over, the server would still give the names.

The answer of the lock call deletes the vault cookie. So an unlock waits in this tab for the end of a running lock call. If another tab has unlocked in the meantime, the 204 locks the page again. This late answer can end the new session too, and that is safe. A fault says nothing then.

After a lock, the page counts as locked until an unlock in this tab or the message `opened`, also when `/api/me` still says `OPEN`.

**The time between a new unlock and the answer of `/api/me`.** "Unlock again now" (section 14.1) makes a new session while the page stays. The page does not know the ends of this session before `/api/me` answers, and the old end can pass in this time. Then the page and its typed input stay, and the page waits for the answer.

- **The longest time is 5 seconds (T)**, and it counts from the "yes" of the service to the unlock. This "yes" is the proof that a new session was made. Content never stays longer than this after the old end without the ends of the new session: then the page locks. With a new unlock more than 5 seconds before the old end, the page locks at the old end.
- Without the "yes", nothing changes: the page locks at the old end, also while an unlock or a question to `/api/me` is on its way.
- An error of `/api/me` is no answer, so the 5 seconds go on. Any answer ends them: `OPEN` brings the new ends, each other state locks at once, and an end that is over locks within 1 second.
- A lock wins at once: "Lock now", the message `locked` of another tab, a poll, or `vault_locked`. It ends the 5 seconds for good, and no later answer opens the page again.
- The 5 seconds are the longer one of the clock of the device and the time that the page has run. So a clock that is set back does not make them longer, and after a sleep they are over. A clock that is set forward makes them shorter: then the page locks early.
- Only the tab of the unlock waits. Another tab hears `opened` and removes its content by itself (next point).

**Another login in another tab.** All tabs have one login. A tab that shows an open vault and hears `opened` has missed a lock, and the person who unlocked can be another one. It does the steps 1 to 4 at once, stays on its page and reads its data again with the login of now. A part of the page that keeps content in its own state is built again in the same moment: on P05 the list, so a chosen row and an open form for a name are gone, with the typed text. The upload panel stays open, because it must say that files were removed (section 3.5). The same happens when `loginMark` of `/api/me` is another one than the last one that this page saw. A missing mark changes nothing. The files that wait have their own guard (section 3.5). A reload ends this: then only the answer of the server counts. In `SETUP` nothing is locked in the page: the data goes away, and the set-up goes on.

**Back/forward cache.** When the browser keeps the page (`pagehide` with `persisted`), the page removes all of its content and does the steps 1, 3 and 4. When it comes back (`pageshow` with `persisted`), it loads again and asks the server.

**Target:** no opened data in the page 1 second (T) after the lock, in any visible tab. The second counts from the moment when this browser hears of the lock. A hidden tab can be slower, because browsers slow down its timers; it is cleared before it is shown again. JavaScript cannot erase memory for sure. The app does not claim it.

**What stays after a lock:** the return path; for P12 the number of the section and of the field on the page, not their IDs; and the files that were not sent yet or were refused. They are files of the user's own device, and only the number of those that still wait is shown. A logout, a reload or another login (section 3.5) drops them. Refused files also go away after an unlock when the question about the login gets no answer and no other file waits. Nothing else stays.

**Messages on the channel:** `locked`, `opened`, `logged-out`, `preferences`. They hold no content. After `locked`, a tab does the steps 1 to 7 without step 6; a tab that is locked already only asks `/api/me` again, as each tab does after `locked`. An answer from before an `opened` does not count as locked. "Lock now" sends `locked` before the call and again after its end: a tab that starts during the call does not hear the first message and can read `OPEN`. `logged-out` is sent at "Log out", at `login_required` and when `/api/me` says `ANONYMOUS`: a logout in a new tab (middle click) is seen only there. A tab that is `ANONYMOUS` itself ignores it, and so does a page that needs no login and knows no user. After `logged-out`, a tab clears all, deletes the return path and opens `/welcome` with "Your login ended."; a page that needs no login loads again. After `preferences`, a tab reads the theme and the language again. After `opened`, other tabs ask `/api/me`. The vault cookie belongs to the browser, so one unlock opens all tabs of this browser.

**Activity.** A request has `userAction: true` only if a click, a key or a drop started it. Reading a long page makes no request. So if the page saw a real event (`isTrusted`: key, pointer, wheel, touch) since the last activity call, it sends `POST /api/vault/activity`, max once per 30 seconds (T, see [01](01-keys-and-sessions.md), section 10.3). No event, no call. Moving the mouse alone does not count. The page sends it only while it knows an end time of the vault, does not ask for a new one after a change of the session, and is not locked. A key that is held down counts once.

While `D-LOCK-WARNING` is open, keys and clicks in this tab do not count as activity. Only "Stay open" or a new unlock makes the time longer. After Escape they count again, but not the Escape that closed the warning. Activity in another tab of the same browser still counts, and then the warning closes here with the next answer of the server. An activity call that runs when the warning opens goes on.

Four calls of the page end the vault session of this browser or replace it: the unlock of a set-up that goes on, "Start again" or "Make a new code" in the set-up, "Unlock again now" in `D-LOCK-WARNING`, and the logout. Before such a call, the page stops an activity call that runs, and it sends no other one until the answer is there. It also stops the question to `/api/me` that can follow an activity call (below). Else the old session gets `vault_locked`.

The page can do this only for its own tab, but all tabs of a browser have one vault cookie. So `vault_locked` for the activity call never locks by itself: it can be of a session that another tab has just replaced, and only the server knows it. The page asks `/api/me` once, with a new call: one that runs already can bring an old answer. Until the answer is there, the page starts no new read of opened data.

- The answer has an end time, and the state is `OPEN` or `SETUP`: the page stays, and no other tab hears of it. In `SETUP` only the end time tells if there is a session.
- Any other answer, an error, or no answer in 1 second (T): the page locks at once and tells the other tabs. In `SETUP` only this tab drops its data, and it sends no message: another tab can open the vault just then.

After each other call, `vault_locked` locks at once.

An import is one user action: only the start of the upload has the activity header, not each file.

---

## 5. Unlock secrets in the browser

Formats, labels and server checks: [01](01-keys-and-sessions.md). This section fixes the call sites.

| File in `session/`                                                                                                                | Job                                                                                                                                                                         |
| --------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `unlockSecret.ts`                                                                                                                 | For both kinds: 160 bits from `crypto.getRandomValues`, text form, check group per kind, reading of entered text (01, section 7)                                            |
| `unlockKey.ts`                                                                                                                    | HKDF-SHA-256 with WebCrypto, sends the 32 bytes as raw body, overwrites the arrays                                                                                          |
| `vaultCode.ts`                                                                                                                    | The three uses of the form (save, test, unlock) with their `autocomplete` and texts. Makes a new code. Goes from the entered text to the unlock key                         |
| `recoveryKey.ts`                                                                                                                  | Makes a new recovery key. Gives its text only after the vault has taken the unlock key. Goes from the typed groups to the unlock key                                        |
| `qrSquares.ts`                                                                                                                    | The squares of the QR code from the text (uqr). `RecoveryKeySheet` draws them as one path                                                                                   |
| `keyCode.ts`, `camera.ts`, `scanStop.ts`, `loadScanner.ts`, `useKeyScan.tsx`                                                      | The 9 groups from the text of a QR code. The camera from its start to its end. What ends a scan from outside. The own chunk. The button and the sentences beside the fields |
| `VaultCodeForm.tsx`, `VaultCodeSheet.tsx`, `RecoveryKeySheet.tsx`, `RecoveryKeyInput.tsx`, `RecoveryKeyForm.tsx`, `QrScanner.tsx` | The only components that see a secret                                                                                                                                       |

Rules:

1. The secret lives in a `Uint8Array` inside one function. It is overwritten in `finally`. The secret and its text are never in React state, a query, a store, an error, a URL, a log or a request body. Only the unlock key travels.
2. The fields for the vault code and the recovery key are uncontrolled. The code reads them once at submit and then empties them, also after a mistake or a fault. One exception: after a mistake that the browser finds, the 9 fields of the recovery key keep their text, because the person compares each group with the paper. They are emptied when the check starts, and when the page is left. A vault code in these fields is emptied at once: it is not on this paper, and it opens the vault. The fields have no `value` for React: React would keep it, and write it into the attribute of the element. An entered text is a JavaScript string and cannot be overwritten; this limit is known.
3. The browser finds mistakes before a request: a wrong character, a wrong length, a wrong check group, and in a test the other kind of key. A test with a known code searches all request bodies for its text and its bytes.
4. The browser makes a secret only after the user pressed "Show my vault code" or "Show my recovery key". The text that is shown is written to the page through a DOM reference, not through state.
5. The QR code of the recovery key holds only the key text, never a web address. Else a phone camera app would open the address and send the key to a server. The vault code has no QR code.
6. The app has no button to copy or download the recovery key. The vault code and its user name each have a "Copy" button for users whose password app does not offer to save. Text beside it: "Other programs can read the clipboard. The app cannot empty it for sure."

7. The camera is one more way to type the 9 fields, and never the only one. Rules for `QrScanner`:

| Point                                                          | Rule                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| -------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Start                                                          | Only the press of "Scan the code" loads the scanner, in its own chunk, and asks for the camera, without sound                                                                                                                                                                                                                                                                                                                                                                                   |
| Off                                                            | At a result, at Escape, at "Stop the camera", when the page is hidden, at a lock (also of another tab while this page is locked already), when the form is sent, when the page goes away, and after 60 s. The 60 s begin when the camera is on, because the question of the browser for the permission takes its own time. All the others count from the press on, also while the scanner still loads: then the camera never goes on. Escape then does not also shut a dialog around the fields |
| Picture                                                        | It stays in the memory of the browser. The app takes one, makes it smaller (longest side max 800 pixels, because the page waits for the library), gives it to the library and overwrites it. Nothing is sent, stored or written to a log. The pictures that the browser itself holds for the video cannot be overwritten; this limit is known                                                                                                                                                   |
| Result                                                         | Only a text of the form `DV1:` (01, section 7.1) goes on, as text into the 9 fields. The person sends it, and it is checked like a typed one                                                                                                                                                                                                                                                                                                                                                    |
| Another code                                                   | "This is another code. Use the one on the paper with your recovery key." (de: "Das ist ein anderer Code. Nehmen Sie den auf dem Papier mit Ihrem Wiederherstellungsschlüssel."). Its text is never shown and never opened. The camera goes on                                                                                                                                                                                                                                                   |
| No camera, no permission, time over, scanner not loaded, fault | One sentence with the reason, and "type the key". The fields always work                                                                                                                                                                                                                                                                                                                                                                                                                        |
| Library                                                        | Only `qr/decode.js`, with our own camera code. The `BarcodeDetector` of a browser is not used: some browsers have none, and two ways need two tests. An independent reader reads each version of the library as a whole before we take it, because it sees the key. `qrLibrary.test.ts` holds the version that was read, and is red at another one                                                                                                                                              |

**Form for the vault code** (`VaultCodeForm`; attributes: [01, section 8.1](01-keys-and-sessions.md)). It is a real `<form method="post">` with a submit button, so that a password app can save and fill the code. The script draws the form and always stops the normal submit.

| Part                                        | Rule                                                                                                                                                                                                                                                                                                                                                                                                                      |
| ------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| User name                                   | Read-only and visible. One fixed text: `appName` of `GET /api/public-config` + ` vault`, not translated. It is the same at the first save, at each unlock and in a replacement. No vault ID and no user data. The name that the user gave the vault is locked, so the unlock page does not know it                                                                                                                        |
| Vault code                                  | `type="password"`. `autocomplete="new-password"` where a new code is saved, else `current-password`. No `maxlength`: the code may have hyphens or not. No `name`. A new code is only to read: nobody can choose an own code. A password app can still write into such a field, for example the old code. So the form compares the field with the code that the page put there, and stops if it is another one             |
| "Show"                                      | Changes the type to `text` and back. It changes back before the submit. Not where a new code is saved: the sheet above the form shows this code already                                                                                                                                                                                                                                                                   |
| Heading where a new code is saved           | "For your password app" ("Für Ihre Passwort-App"), above both fields, with "It is the same code. A password app can save it from here." ("Es ist derselbe Code. Eine Passwort-App kann ihn von hier speichern."). A password app saves only from a field. Without these words, a person does not know why the code stands there twice. The reference design does not have them                                            |
| Pasting                                     | Permitted                                                                                                                                                                                                                                                                                                                                                                                                                 |
| Help text where a new code is saved         | "Your password app can offer to save it when you go on. It may not ask you. Then make a new entry by hand, with this user name and this code." (de: "Ihre Passwort-App kann anbieten, ihn zu speichern, wenn Sie weitergehen. Vielleicht fragt sie nicht von selbst. Legen Sie dann selbst einen neuen Eintrag an, mit diesem Benutzernamen und diesem Code.") In a test by hand, the password app of a phone did not ask |
| Help text in the other forms, once per page | "Let your password app fill in the code. If it does not offer the code, check the address of this page first."                                                                                                                                                                                                                                                                                                            |

**Texts for mistakes in the field**

| What the browser finds                                        | Text                                                                                                                  |
| ------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------- |
| Empty                                                         | "Enter the vault code."                                                                                               |
| Wrong character                                               | "Group 3 has a wrong character."                                                                                      |
| 32 characters                                                 | "The check group is missing: the last 4 characters."                                                                  |
| Another length                                                | "0 characters are missing. The code has 36 characters." or "0 characters too many. The code has 36 characters."       |
| Wrong check group, or another text in the field of a new code | "There is a mistake in the code. Compare it with the one that you saved."                                             |
| The other kind, at an unlock or a fresh check                 | No text. The browser goes on with this kind (01, section 7.2)                                                         |
| The other kind, in the test of a new code or key (P02, P23)   | "This is your recovery key, not your vault code." or "This is your vault code, not your recovery key." The page stops |

---

## 6. Shell, layout and common states

The layout is version 1, "The Desk" (D20). [design/reference](../../design/reference/README.md) has a picture and an HTML file for each page, state and dialog. This part decides about content, texts and states; the reference decides about layout and look. The comparison is in [part 10, section 14.3](10-testing-and-quality.md#143-comparison-with-the-reference-design).

### 6.1 Widths

| Name    | Width          | Rule                                                                                          |
| ------- | -------------- | --------------------------------------------------------------------------------------------- |
| Phone   | 320 to 639 px  | One column, bottom navigation                                                                 |
| Tablet  | 640 to 1023 px | One column, or two with a narrow second one; side navigation closed to icons with words below |
| Desktop | from 1024 px   | Side navigation open, two or three columns                                                    |

Text columns have max 75 characters. Pages work at 320 px without scrolling in two directions, except page images, wide tables and the split view (WCAG 1.4.10 permits this). The fill guide is designed for desktop first (NFR-65), but it is usable on a phone.

### 6.2 Shell

```text
Desktop
+----------------------------------------------------------------------+
| [skip to content]                                                    |
| app.name          (search: Ctrl+K)      [Open - 14 min v] [Lock now] |
+-----------+----------------------------------------------------------+
| Home      |  notice bar (only if there is something to say)          |
| Documents |  h1 Page name                          [primary action]  |
| Search    |                                                          |
| Years     |  content                                                 |
| Analyst   |                                                          |
| Questions |                                                          |
| Sources   |                                                          |
| --------- |                                                          |
| Activity  |                                                          |
| Settings  |                                                          |
| Admin *   |                                                          |
+-----------+----------------------------------------------------------+
* only with a role

Phone
+--------------------------------+
| app.name       [Open 14] [Lock]|
| h1 Page name                   |
| content                        |
|                                |
+--------------------------------+
| Home Docs Years Analyst More   |
+--------------------------------+
```

| Part                | Content and behaviour                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| ------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Skip link           | First focus on each page. Goes to `main`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| Vault state button  | `LockState`: icon and word "Open" with the minutes left until the nearer end time (a minute that has started counts), or "Locked". From "Lock now" until the answer of the server it says "Locking the vault" (de: "Tresor wird gesperrt"), and after a failed call "Not sure if locked" (de: "Unklar, ob gesperrt"), both with the open lock. The other tabs say "Not sure if locked" also while the call runs. On a phone, the words are "Locking" and "Not sure" (de: "Wird gesperrt", "Unklar"). Without the end times from the server it shows only the word. Not shown before the user has a vault. The menu has: "Stay open" ("Unlock again now" when the total time ends first), "Lock now", "Lock everywhere", the two end times, "Log out". The minutes are not announced |
| Lock now            | Always visible when the vault is open. A shortcut comes later with a key that no browser and no common password app uses                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| Notice bar          | One line, the most important one of: the vault was not locked; "Stay open" failed and the warning is not open; no connection; no more vault memory; key change is running ("New keys: 0 of 0 done"); AI limit at 80% or 100%; damaged method list; a new vault code or recovery key is not finished; recovery key was used, make a new one                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| Navigation          | Real links in `nav`. The current page has `aria-current="page"`. Questions shows the number of open questions as text                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| More (phone)        | Search, Questions, Sources, Activity, Settings, Admin, Log out                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| Locked or in set-up | Only links that work: Sources, Activity, Settings, Admin (only with a role), Privacy, Log out, and the button "Unlock". Before the user has a vault, "Set up your vault" is in its place. While the account is deleted, there is no Sources and no "Unlock". On a phone, Admin, Privacy and Log out are in More                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |

**Which pages have the shell:**

| Page or state                                                                          | Around the page                                                                                                                                                                                                                                    |
| -------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| P01                                                                                    | Only the name of the app. Its footer stands after `main`                                                                                                                                                                                           |
| X7                                                                                     | Nothing (section 14.7)                                                                                                                                                                                                                             |
| P02, P31, X1 to X4, X6, and X5 for the missing shell (section 2.4)                     | Name of the app, link to P31, language. P02 has it as soon as the user is known, also while the file of the shell is on its way                                                                                                                    |
| Any other page as long as nobody knows the user or the file of the shell is on its way | Only the name of the app, without a link or a button. Without a known user, the page can still go to P01 or P03, and a button that goes away during a press does nothing. With a start screen (X1 to X3) or "Page not found": as in the row of P31 |
| Any other page with `OPEN`                                                             | The whole navigation                                                                                                                                                                                                                               |
| Any other page with `NO_VAULT`, `SETUP`, `LOCKED` or `CLOSING`                         | The navigation of the row "Locked or in set-up"                                                                                                                                                                                                    |

"Lock everywhere" asks once: "All open vaults of your account are locked, also on other devices. Work that did not start waits for the next unlock."

"Log out" goes to `/api/auth/logout` as a page load. Before this, `lockPage('LOGOUT')` runs, `logged-out` is sent to the other tabs in place of `locked`, and `docvault.return` is deleted: the next user of this tab must not get the path of the user before.

### 6.3 Common states

Each page sheet names only what is special. If a sheet says "common", this table applies.

| State         | What the user sees                                                                                                                         | Rule                                                                                                                                                      |
| ------------- | ------------------------------------------------------------------------------------------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Start**     | The frame with the name of the app. After 1 s (T): "The page is loading." with grey shapes and the progress sign (`Skeleton` with a title) | Until `/api/me`, the file of the shell and the file of the page are there. A shorter wait shows nothing. After 10 s (T): "This takes longer than normal." |
| **Loading**   | Grey shapes in the form of the content (`Skeleton`), after 200 ms (T). `aria-busy` on the region, one announcement "Loading"               | Old data stays while new data loads. No full-page spinner                                                                                                 |
| **Empty**     | One sentence why it is empty and one button for the next step (`EmptyState`)                                                               | "No data" and "no match for the filter" are two different texts                                                                                           |
| **Error**     | `ErrorPanel`: text by code, "Try again", request ID under "Details"                                                                        | Only the part that failed. Typed input stays                                                                                                              |
| **Locked**    | The unlock page. No old content, not even blurred                                                                                          | Section 4                                                                                                                                                 |
| **Waiting**   | `JobState` with the word, the reason and what continues it                                                                                 | A state with a waiting reason always names the action of the user                                                                                         |
| **Partial**   | The part that is there, and a line that says what is missing                                                                               | For example "Text is there. Values are not read, because there is no AI consent."                                                                         |
| **Saving**    | The button says "Saving...", the form is locked with `<fieldset disabled>`                                                                 | No double send                                                                                                                                            |
| **Old state** | Bar "No connection. The state is from 00:00."                                                                                              | Buttons that change data stay active and give an error text if they fail                                                                                  |
| **Not found** | "This does not exist, or it was deleted." Link to the list                                                                                 | Same text for an ID of another user                                                                                                                       |

### 6.4 Notices

- A **toast** only confirms something small that the user did ("Saved"). It stays 6 s (T) and pauses with pointer or focus. It has a "Close" button, which gives the focus back. The polite region (role `status`, section 19) reads it once.
- An error, a loss of data or a needed decision is never only a toast.
- Two dialogs are never open at the same time. A flow with several steps changes the content of one dialog. A second dialog waits until the first one is closed. The one exception is `D-LOCK-WARNING`, because its time does not wait: it opens above another dialog. The dialog below stays as it is, is `inert`, and gets the focus back. All other dialogs wait, also while the warning is open.
- Create and edit forms open in a `SidePanel` (desktop) or as a full page (phone). They are page parts, not extra fixed dialogs. The focus works as in a dialog, and the rest of the page is `inert` too. A dialog can open over a `SidePanel`.

### 6.5 Job and upload states as text

| State                             | Text (en)                                 | Text (de)                                          | Actions                           |
| --------------------------------- | ----------------------------------------- | -------------------------------------------------- | --------------------------------- |
| `RECEIVING`                       | Sending, 0%                               | Wird gesendet, 0 %                                 | Cancel                            |
| `STORED`                          | Stored. Not read yet                      | Gespeichert. Noch nicht gelesen                    | Read now, Delete                  |
| `READING`                         | Reading                                   | Wird gelesen                                       | Cancel                            |
| `SPLIT_REVIEW`                    | Your decision is needed: split this scan  | Ihre Entscheidung fehlt: Scan aufteilen            | Check the split                   |
| `READ`                            | Read                                      | Gelesen                                            | Open                              |
| `FAILED`                          | Reading failed: (reason)                  | Lesen fehlgeschlagen: (Grund)                      | Read again, Open original, Delete |
| `BLOCKED`                         | Virus found. The file can only be deleted | Virus gefunden. Die Datei kann nur gelöscht werden | Delete                            |
| Job `WAITING_UNLOCK`              | Waits for unlock                          | Wartet auf das Entsperren                          | Unlock                            |
| Job `QUEUED`                      | In the queue                              | In der Warteschlange                               | Cancel                            |
| Job `STARTING`                    | Work starts                               | Arbeit beginnt                                     | Cancel                            |
| Job `RUNNING`                     | Work runs since 0 min                     | Arbeit läuft seit 0 Min.                           | Cancel                            |
| Job `RESULT_STORED`               | Done. The result is taken over            | Fertig. Das Ergebnis wird übernommen               | -                                 |
| Job `RESULT_STORED`, vault locked | Done. The result waits for unlock         | Fertig. Das Ergebnis wartet auf das Entsperren     | Unlock                            |
| Job `DONE`                        | Done                                      | Fertig                                             | Open                              |
| Job `CANCELLED`                   | Stopped                                   | Gestoppt                                           | Start again                       |

---

## 7. Start and keys

### P01 Welcome, `/welcome` (FR-01, NFR-31, NFR-32)

**Purpose:** say what the app is and start the login.

**Content, from top to bottom**

1. Name of the app and one sentence: "Keep your documents locked with your own key, find them, and prepare your tax return."
2. Message area, only if there is a reason: "Your login ended.", "You are logged out.", "Your account is deleted.", or the login service is down. The first three come from the list of section 2.3. "You are logged out." and "Your account is deleted." are shown only when `GET /api/me` answers `ANONYMOUS`.
3. Primary button "Log in".
4. Three points with the true sentences of architecture.md 4.2, word by word: `promise.copy`, `promise.no_key`, `promise.session`. Their headings only name the topic and promise nothing.
5. "You need an account. Accounts are made by the operator." (FR-12)
6. Footer: language switch, theme switch, Privacy, version.

**Data:** `GET /api/public-config`, `GET /api/me`. Button: page load of `GET /api/auth/login?ui_locales=…` with the language of the page, `de` or `en`.

| State                                                             | Display                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| ----------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Loading                                                           | The page is static. The button works at once                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| Already logged in                                                 | Goes to the return path or to `/`. Not with the message "Your login ended.": if the service says both, the user would go around in a circle                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| `GET /api/me` or `GET /api/public-config` fails with another code | The page stays as it is. Without a version, no version is shown                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| `login_service_unavailable`                                       | "The login service does not answer. Your documents are not affected." Button "Try again"                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| `login_service_unavailable` after a logout (reason `LOGGED_OUT`)  | "You are logged out of this app. The login service did not answer, so your login there may still be open. Then the next login in this browser needs no password. To end it too, log in and log out again when the service is back." (de: "Sie sind von dieser App abgemeldet. Der Anmeldedienst hat nicht geantwortet. Ihre Anmeldung dort ist vielleicht noch offen. Dann braucht die nächste Anmeldung in diesem Browser kein Passwort. Um auch sie zu beenden, melden Sie sich an und wieder ab, sobald der Dienst antwortet.") Button "Try again". The text stays until the user leaves the page, also when the service is back |
| Unsupported browser                                               | Screen X6                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| Locked, waiting, partial, empty                                   | Do not exist here                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |

**Phone:** one column, the button is visible without scrolling at 320 x 568 px. **Keyboard:** the first Tab after the skip link is "Log in".

The login page itself belongs to Keycloak. Its theme uses the same tokens, words and name ([09, section 11.3](09-build-deploy-operate.md#113-look-of-the-login-pages)).

### P02 First run, `/setup` (FR-02, FR-03, FR-05, FR-11, FR-17)

**Purpose:** make a vault with one tested vault code and one tested recovery key.

```mermaid
stateDiagram-v2
  [*] --> Privacy
  Privacy --> ShowVaultCode: Continue
  ShowVaultCode --> CheckVaultCode: I have saved the code
  CheckVaultCode --> ShowVaultCode: Make a new code
  CheckVaultCode --> ShowRecoveryKey: ACTIVE
  ShowRecoveryKey --> CheckRecoveryKey: I have printed it
  CheckRecoveryKey --> ShowRecoveryKey: Make a new one
  CheckRecoveryKey --> Warning: ACTIVE
  Warning --> [*]: Home
```

**Frame:** heading "Set up your vault", step list "Step 1 of 6" (`Stepper`, with words, not only dots), content, "Continue", and "Stop and continue later", which asks first (table below). There is no Back after a code or key was made. The bar with the button stands after the content and never lies over it. On a low window the large sentence of step 6 is smaller, so its box is in view at 1280 x 720.

| Step             | Content                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              | Actions and calls                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| ---------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1 Privacy        | Short text: what is stored, in which country, what a thief of the database could see, what an AI provider would get and only after consent. Link to P31                                                                                                                                                                                                                                                                                                                                                                                              | "I have read this". No server call. A browser without WebCrypto shows screen X6 in place of the page, before step 1                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| 2 Vault code     | "Your browser makes a random code. You enter it each time you open your vault, and any password app can fill it in for you." Button "Show my vault code", then the code in 9 groups of 4 (`VaultCodeSheet`) with "Copy the code" and "Copy the user name", and the form with the code to save. "The app shows this code only now. If you leave or reload this page, the code is gone." Beside it: "Do not keep the login password, the one-time codes and this vault code all in the same password app." "No password app? Write the code on paper." | "Show my vault code": `POST /api/vault`, `POST .../methods`; the browser makes the code. "I have saved the code": check `ENROL_METHOD`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| 3 Check the code | The code is hidden now, and the field is empty. "Enter the code that you saved." The app never fills the field itself; a password app may do it                                                                                                                                                                                                                                                                                                                                                                                                      | "Check the code": check `TEST_METHOD`. "Make a new code": `POST /api/vault` with `restart: true`, then step 2                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| 4 Recovery key   | What to do with an older vault code (table below). Button "Show my recovery key", then the sheet (below) and "Print". "The app shows this key only now." "Do not take a photo and do not send it by email."                                                                                                                                                                                                                                                                                                                                          | "Show my recovery key": `GET /api/vault`, `POST .../methods` with `replaces` if an older recovery key is there, the browser makes the key, check `ENROL_METHOD`. The page shows the key only after this check: so no paper exists with a key that the vault does not know. "Print": the print function of the browser. "I have the key on paper": `GET /api/vault`, then step 5. If another tab has made a newer key, the page does not ask for the paper of the old one (row "Another tab" below). If the new key replaces an older one, the page says it above the sheet, after the check: "An older paper with a recovery key does not work any more. Do not mix it up with the new one." |
| 5 Check the key  | The key is hidden now. "Type the key from the paper", 9 empty fields of 4 characters, or "Scan the code with the camera" (`QrScanner`, section 5)                                                                                                                                                                                                                                                                                                                                                                                                    | Check `TEST_METHOD` with the typed key. "Make a new key" goes back to step 4 with a new key and `replaces`. The saved key can be on a paper, so "Show my recovery key" then opens `D-FRESH-CHECK` (`REPLACE_RECOVERY_KEY`) first, also after a reload                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| 6 Warning        | The FR-05 sentence, large. If the key replaced an older one: which paper to keep, and what to do with an older paper (table below). "Where do you keep the paper?" (a hint, nothing is stored). Checkbox "I understand this"                                                                                                                                                                                                                                                                                                                         | "Open my vault" works only with the tick, else "Tick “I understand this” first." It asks `GET /api/me` again and goes to `/`. Two ways lead to `/` without the tick, because the vault is ready and open: a reload in step 6, and "Make a new key" in step 5 after the service has taken the key and only its answer got lost. A third way out is the logout with "Stop and continue later"                                                                                                                                                                                                                                                                                                  |

**Recovery key sheet** (`RecoveryKeySheet`, screen and print):

```text
app.name - Recovery key                         Key no. 0   1970-01-01

   TEST  TEST  TEST  TEST        [ QR code       ]
   TEST  TEST  TEST  TEST        [ min 35 mm (T) ]
   Check group: TEST

This key opens your vault. Keep it where you keep your passport.
If you lose all keys, the data is gone. We cannot help.
```

Below the QR code, on the page and on the paper: "This picture holds your key. Read it only with this app." ("Dieses Bild enthält Ihren Schlüssel. Lesen Sie es nur mit dieser App."). The camera app of a phone finds no address in it and says that it is not usable. The text does not say that no other app can read it: each program that reads QR codes can show the key. The reference design does not have this text.

The print style shows only this sheet, black on white, also in the dark theme. The key number comes from the service (03, section 9). If the service cannot read it (`contentDamaged`), only the day stands on the sheet: two papers must not have the same number. The page heading is "Recovery key", so a PDF file name from the print dialog holds nothing private. Text beside the button: "Save as PDF is possible in the print window. Then the file opens your vault. Paper is better."

**Typing the key:** small and large letters are equal; `O` is read as `0`, `I` and `L` as `1`; spaces, hyphens and long dashes are ignored; pasting the full key fills all fields; after 4 characters the focus goes to the next field, Backspace in an empty field goes back. Errors are found in the browser first. A character that cannot occur: "Group 3 has a wrong character.", and in the last field "The check group has a wrong character." A wrong check group: "One of the groups has a typing error. Compare each group with the paper." Missing characters: "0 characters are missing. The key has 36 characters." Nothing typed: "Enter the recovery key." The fields with the mistake are marked, and the first one gets the focus. The typed text stays until the check starts. Only a vault code goes away at once (rule 2). A pasted text with 32 characters or more begins in the first field. A shorter one goes in at the cursor if its group has room for it, else it takes the place of this group and the next ones.

| State                                                                                                                         | Display                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| ----------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Loading                                                                                                                       | Step frame with a skeleton                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| Mistake in the code (step 3), code of the wrong kind (step 5)                                                                 | The texts of section 5 below the field. No request                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| The code was shown and is gone: the page was left, loaded again, kept by the browser for "Back", or opened in a second tab    | "Your code cannot be shown again", with the text and the button of "Start again" below. The code is only in the page, so nothing can bring it back                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| `method_test_failed`                                                                                                          | "The code did not open the vault. It is not used. Is it an older code? Enter the newest one, or make a new code." The user can try again: the field is empty, and the button says "Try again". For the recovery key: "The key did not open the vault. It is not used. Is it an older paper? Type the newest key, or make a new key."                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| Another tab has changed the vault, or an answer got lost (`not_found`, `state_conflict` or `unlock_failed` in step 3)         | The page reads the vault again and goes on with its state. It says why: "The vault has changed. Another tab has changed it, or an answer got lost. This page shows the new state now." The focus goes to the heading, and the change is announced                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| "Stop and continue later", in each step                                                                                       | It logs the user out, so a dialog says it first: "Stop and continue later?" (de: "Aufhören und später weitermachen?"), "This logs you out. To come back, you need your password and a one-time code." (de: "Damit melden Sie sich ab. Wenn Sie zurückkommen, brauchen Sie Ihr Passwort und einen Einmalcode.") and one of the next four sentences. Buttons "Log out" and "Stay here". Escape stays too                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| The dialog in step 2 with the code on the page, and in step 3                                                                 | "If your vault code did not pass its test, the app makes a new code the next time. Keep the code that you saved until a new code has passed its test." (de: "Wenn Ihr Tresorcode die Prüfung nicht bestanden hat, macht die App beim nächsten Mal einen neuen Code. Behalten Sie den gespeicherten Code, bis ein neuer Code die Prüfung bestanden hat.") The logout closes the vault, and an untested code cannot open it again. But the page cannot know that the code is not tested: the test can still run, its answer can be lost, and another tab can have done it. So this dialog never says that a code or key is lost, and never tells the person to delete or destroy one. The next row has the rule for all texts                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| An older code or paper, in all texts of the set-up and the unlock page                                                        | No text tells the person to delete a code or to destroy a paper before the app knows that a newer one opens the vault. Two places may say it. Step 4, where a vault code has passed its test: "Only one vault code opens your vault now: the one that passed its test. Delete an older one only after you have opened the vault with the code that you keep." (de: "Nur ein Tresorcode öffnet jetzt Ihren Tresor: der Code, der die Prüfung bestanden hat. Löschen Sie einen älteren erst, wenn Sie den Tresor mit dem Code geöffnet haben, den Sie behalten.") It names no code as the right one, because the page can be wrong about it: after a lost answer or a second tab, the last code that the person entered can be one that did not pass. And step 6, where the new recovery key has passed its test, if it replaced an older one. It names what stands on the right paper: "Keep the paper “Key no. 0, 1970-01-01”. Only this recovery key opens your vault now. Destroy an older paper if its number is lower. Keep a paper without a number until you have opened your vault with one of your papers. If two papers look the same, keep both until one has opened your vault." (de: "Behalten Sie das Papier «Schlüssel Nr. 0, 1970-01-01». Nur dieser Wiederherstellungsschlüssel öffnet jetzt Ihren Tresor. Vernichten Sie ein älteres Papier, wenn seine Nummer kleiner ist. Behalten Sie ein Papier ohne Nummer, bis Sie Ihren Tresor mit einem Ihrer Papiere geöffnet haben. Wenn zwei Papiere gleich aussehen, behalten Sie beide, bis eines Ihren Tresor geöffnet hat.") Only a lower number ends a paper. The right paper can have no number, because the person wrote it by hand. And a paper of a vault from before "Start again" can have the same number and day, or a higher number. If the service cannot read the number, there is no such order: "Keep the paper “1970-01-01”. An older paper can have the same day, but it opens nothing. Keep a paper without a number until you have opened your vault with one of your papers. If two papers look the same, keep both until one has opened your vault." (de: "Behalten Sie das Papier «1970-01-01». Ein älteres Papier kann denselben Tag haben, aber es öffnet nichts. Behalten Sie ein Papier ohne Nummer, bis Sie Ihren Tresor mit einem Ihrer Papiere geöffnet haben. Wenn zwei Papiere gleich aussehen, behalten Sie beide, bis eines Ihren Tresor geöffnet hat.") A test reads all these texts in both languages |
| The dialog in step 4 with the key on the page, and in step 5                                                                  | "Your vault code stays, and you need it too. If your recovery key did not pass its test, the app makes a new key the next time. Keep the paper until a new key has passed its test." (de: "Ihr Tresorcode bleibt, und Sie brauchen ihn dann auch. Wenn Ihr Wiederherstellungsschlüssel die Prüfung nicht bestanden hat, macht die App beim nächsten Mal einen neuen Schlüssel. Behalten Sie das Papier, bis ein neuer Schlüssel die Prüfung bestanden hat.")                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| The dialog in step 4 without a key on the page, also in "Continue with your set-up"                                           | "The set-up then goes on. You also need your vault code." (de: "Dann geht die Einrichtung weiter. Sie brauchen auch Ihren Tresorcode.")                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| The logout runs                                                                                                               | The dialog stays, and its button says "Logging you out..." (de: "Sie werden abgemeldet..."). "Stay here" goes away, and Escape does nothing: the page cannot stop the logout. A test with a lost answer does not ask the vault now. After 10 seconds the question comes again: the browser can have stopped the logout, and no event tells the page. A slow logout can have ended the login by then, so the page also asks `GET /api/me`, and with `ANONYMOUS` it opens `/welcome`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| No answer to the test in step 3 or 5 (`network`, `service_unavailable`, or an error that says nothing about the test)         | The error stands below the field, and the person can try again. The page reads the vault, and again each 5 seconds until the service answers. If the vault has taken the code or key, the page goes on. From step 3 it goes to "Continue with your set-up", with the notice "The vault has changed": another tab can have tested its own code, so the person enters the code once more. From step 5 it goes to step 6                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| The dialog in step 6                                                                                                          | "Your vault is ready. You then open it with your vault code." (de: "Ihr Tresor ist bereit. Sie öffnen ihn dann mit Ihrem Tresorcode.")                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| The dialog in all other cases                                                                                                 | "The set-up then goes on." (de: "Dann geht die Einrichtung weiter.")                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| Continue later                                                                                                                | Opening `/setup` again: a tested vault code stays, the user unlocks with it, and step 4 starts with a **new** recovery key. If the old recovery key was already saved in the vault (`ENROLLED`), the user first confirms with the vault code in `D-FRESH-CHECK` (`REPLACE_RECOVERY_KEY`). A code that was not tested opens nothing: "Start again" (next rows), then step 2 with a new code. A code that is saved and not tested: step 3 goes on. The page learns only from the answer of the check whether the session is still open (next row). All cases: 01, section 9.1                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| Vault session ended (`vault_locked` in step 3)                                                                                | The service gives this code before it looks at the state of the vault code. So the page reads the vault again. Vault code `ENROLLED`: "Your session ended for safety", "Your code was not tested, so it does not open the vault.", then the text and the button of "Start again". Vault code `UNTESTED`: "Your code cannot be shown again". Vault code `ACTIVE`: it stays, and the page shows the next row. Vault `ACTIVE`: `/unlock`, or the home page if the vault is open. If the vault cannot be read: the common error with "Try again"                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| "Make a new code" or "Start again" in an old tab                                                                              | The page reads the vault first and does not delete a tested code that it sees: the set-up goes on with it. If another tab passes the test in the moment between, the code can go away. Then the person makes a new code, and no data is lost. "This code is lost" may delete a tested code. While a new vault is made, the test of the old code cannot be sent                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| Vault session ended after the test of the vault code (`vault_locked` in step 4 or 5)                                          | "Continue with your set-up", "Your session ended for safety. Enter your new vault code to continue.", the form for the vault code, and below it "This code is lost" with "Start again" (next row)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| The recovery key was shown and is gone: the page was left, loaded again, or kept by the browser for "Back"                    | "Continue with your set-up", "Your vault code is tested and stays. Enter it. Then the app makes a new recovery key.", with the same form. A recovery key in this field: the text of section 5, and no request                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| Another tab has changed the vault (`not_found` or `state_conflict` in step 4 or 5, `unlock_failed` in step 5, or a newer key) | The page reads the vault again and goes on with its state. For a newer key this is "Continue with your set-up" with "The vault has changed." above it: the old paper is of no use, and the app makes a new key. If the service has taken the key and only its answer got lost, step 6 comes. While the page looks, the button says "Checking the key..." and no error is shown                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| `too_many_requests` in step 3, in step 5 or in "Continue with your set-up"                                                    | As on P03: "Too many tries. Wait 0 minutes." The field is not there and the button is off until then: "Possible again in 0 minutes." It counts down, and the field comes back by itself. The focus goes to the heading. At the end the page says "You can try again now.", and the focus goes to the field if it was on a button that is gone. The service counts the tries of the person, so all steps have the same wait. A wait that ends while another step is open is not announced. Exception: a new vault has no failed tries (01, section 8.4), so "Make a new code" and "Start again" end the wait as soon as `POST /api/vault` has worked. The wait also ends when the page reads the vault again and it has another ID, because another tab has made a new one. "Make a new code", "Make a new key" and "This code is lost" stay. An answer without `Retry-After`: the field stays, with "Too many tries. Wait some minutes." below it                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| The vault code of the set-up is lost or was not tested                                                                        | "Start again": deletes the empty vault and makes a new one (`POST /api/vault` with `restart: true`). Text: "No document is lost, because the vault is empty. Did you save a code before? Keep it until a new code has passed its test." (de: "… Haben Sie vorher einen Code gespeichert? Behalten Sie ihn, bis ein neuer Code die Prüfung bestanden hat.") The code of another tab can work, and before "Start again" a tested code still works                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| Error                                                                                                                         | Common. The step stays. If no code or key was made: "No code was made." or "No key was made.", and the reason                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |

**Phone:** same steps, one column. The QR code is hidden on a phone screen under "Show QR code", but always printed. If the phone cannot print: "Write the key by hand. It has 36 characters. Write the number and the day on the paper too." (de: "Schreiben Sie den Schlüssel von Hand ab. Er hat 36 Zeichen. Schreiben Sie auch die Nummer und den Tag auf das Papier.") **Keyboard:** Enter continues; no timer; focus goes to the heading of each step. The step change is announced.

### P03 Unlock, `/unlock` (FR-02, FR-14, FR-34)

**Purpose:** open the vault with the vault code or the recovery key.

**Content:** lock icon with the word "Locked" (during a lock call "Locking", after a failed one "Not sure if locked", both with the open lock); heading "Unlock your vault"; the reason of the last lock, if the page knows it ("Locked after 15 minutes without activity." or "You locked your vault.", de: "Sie haben Ihren Tresor gesperrt."); the form for the vault code (section 5) with the primary button "Unlock"; second link "Use the recovery key"; line "0 tasks wait for unlock", only if there are any; links "Log out", "I lost all my keys" (goes to P27).

```mermaid
sequenceDiagram
  participant U as User
  participant B as Browser (session/)
  participant V as vault-service
  U->>B: Vault code (filled in, pasted or typed), "Unlock"
  B->>B: Check group and kind. A mistake stops here
  B->>V: POST /api/vault/checks (purpose UNLOCK, kind)
  V-->>B: check ID, method ID
  B->>B: Unlock key = HKDF(20 bytes), then overwrite the bytes and empty the field
  B->>V: PUT /api/vault/checks/{checkId}/unlock-key (32 bytes, raw)
  V-->>B: Vault cookie, end times
  B->>B: New open period, tell other tabs, go to the return path
```

**With the recovery key:** the same page shows "Type the recovery key from your paper." (de: "Geben Sie den Wiederherstellungsschlüssel von Ihrem Papier ein."), `RecoveryKeyInput`, the button "Unlock with the recovery key", "Scan the code" (`QrScanner`, section 5) and "Use the vault code", which goes back. The first field has the focus. The two links are not there while a check runs. The next part comes with the replacement on P23, because until then its steps lead nowhere: after the unlock, one page part (not a dialog) says "You used your recovery key" and offers two steps in this order: 1. replace the vault code, 2. make a new recovery key. Each step opens P23. "Later" closes the part, and the notice bar keeps the hint.

**Data:** `GET /api/jobs` for the waiting count. The page does not read the methods: the service finds the active one of each kind.

| State                                                         | Display                                                                                                                                                                                                                                                                             |
| ------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Loading                                                       | Nothing to load. The field and the button work at once                                                                                                                                                                                                                              |
| In work                                                       | The field is off, button text "Opening the vault..." (target 5 s, L63). A full vault shows a progress sign without a percentage                                                                                                                                                     |
| The code has a mistake                                        | "There is a mistake in the code. Compare it with the one that you saved." below the field, or the wrong group. No request                                                                                                                                                           |
| Code of the other kind                                        | The browser sees it from the check group and unlocks with this kind. After a recovery key, the page part of the recovery key is shown. In the fields of the recovery key: the same the other way round                                                                              |
| `unlock_failed`                                               | "This key does not open your vault. Is it an older code? Use the newest one, or the recovery key." After a recovery key, in each of the two forms: "This key does not open your vault. Is it an older paper? Use the newest one." The check group tells the kind, and not the field |
| `check_expired`, or `not_found` for a check of an older login | "The time was over. Enter the code again.", or after a recovery key "Enter the key again." (de: "Geben Sie den Schlüssel noch einmal ein.") The field is empty after each try, and the next try starts a new check                                                                  |
| `too_many_requests`                                           | "Too many tries. Wait 0 minutes." The field is not there and the button is off until then: "Possible again in 0 minutes." It counts down. At the end the page says "You can try again now.", and the focus goes to the field if it was on the button that is gone                   |
| `vault_capacity_reached`                                      | "Too many vaults are open at the moment. Try again in a few minutes. Your data is not affected."                                                                                                                                                                                    |
| `method_list_damaged`                                         | The vault stays closed (01, section 6.2). "The list of your keys was changed in a wrong way. Your data was not changed. Contact the operator." The field is not there and the button is off: "No button repairs this. The vault stays closed."                                      |
| Vault opened in another tab                                   | Goes on by itself                                                                                                                                                                                                                                                                   |

**Phone:** field and button in the lower half, reachable with the thumb. **Keyboard:** the field of the vault code has the focus, Enter starts.

---

## 8. Home and documents

### P04 Home, `/` (FR-05, FR-11, FR-30, FR-32, FR-34)

**Purpose:** show the next step and what waits for the user.

| Block              | Content                                                                                                                                                                                                | Source                                            |
| ------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------- |
| 1 Next step        | One card with one button. First match wins: upload the first papers; decide a split; check values ("0 values to check"); add missing papers; open the fill guide; freeze the filed copy; nothing to do | calculated in the browser from the calls below    |
| 2 Work in progress | Number of uploads that are read now, that wait or that failed. Link "Show" to P05. Time estimate (see P05)                                                                                             | `GET /api/uploads`                                |
| 3 Current year     | Year, state of the return, checklist "0 of 0 papers are here", number of values to check. Links to P10, P11, P12                                                                                       | `GET /api/periods`, `GET /api/periods/{periodId}` |
| 4 Open questions   | The newest 3, link "All"                                                                                                                                                                               | `GET /api/open-questions`                         |
| 5 Last documents   | The newest 5 with name, type, state                                                                                                                                                                    | `POST /api/documents/query`                       |
| 6 AI cost          | Only from 80% of the limit                                                                                                                                                                             | `GET /api/ai/use`                                 |

The current year is the newest year that the pack supports in full and that is not frozen. If there is none, it is the newest year.

| State                                                   | Display                                                                                                                                                                                                                                      |
| ------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Empty (new vault)                                       | "Your vault is empty and only you have the keys." Three steps: 1 upload papers, 2 check what the app read, 3 use the fill guide. Button "Upload documents". Second card: "Who belongs to your household?" leads to the household part of P22 |
| Loading                                                 | Each card has its own skeleton. A slow card does not stop the others                                                                                                                                                                         |
| Error                                                   | Per card                                                                                                                                                                                                                                     |
| Waiting                                                 | "0 files wait in the queue. They continue only while your vault is open (until 00:00)."                                                                                                                                                      |
| Index is built after the unlock (`service_unavailable`) | "Your documents are being prepared." per card, no numbers                                                                                                                                                                                    |

**Phone:** cards one below the other in the order 1, 2, 3, 4, 5, 6. **Desktop:** card 1 over the full width, then two columns. **Keyboard:** each card is a section with a heading; the card itself is not a button.

### P05 Documents, `/documents` (FR-10, FR-20, FR-24, FR-26, FR-32 to FR-35, FR-41)

**Purpose:** find, add and manage documents.

```text
Desktop
+------------------------------------------------------------------------+
| h1 Documents                                       [Upload documents]  |
| [ In work (0): 0 reading, 0 wait, 0 failed, 0 need a decision   Show ] |
| Year v  Type v  Person v  Issuer v  Amount v  State v    [Clear all]   |
| 0 documents                                           Sort: newest v   |
| [ ] Name              Type          Year  Person  Issuer   State       |
| [ ] TEST-letter.pdf   (type name)   1970  TEST-A  TEST-B   (?) To check|
| < 1 of 1 >                                                             |
+------------------------------------------------------------------------+
```

**Filters:** year (many), type (many, names from the pack), person, issuer (typing finds entries), amount from/to, check state (`NO_VALUES`, `TO_CHECK`, `CHECKED`), reading state, "possible duplicate". Year, type and person also have "not known". The number of documents per choice is shown if the answer has it. Filters are in the memory store: Back restores them, a lock clears them. `sort` in the URL: `uploaded` (newest first), `name`, `year`, `type`, `issuer`, `review-state`. Page size 50 (L21).

**Row:** link with the name; type; year; person; issuer; state with icon and word; mark "Possible duplicate"; mark "Part of a scan, pages 1 to 1". Row menu: Open, Change details, Download original, Read again, Delete.

**Selection:** checkboxes, then the bar "0 selected: Ask the analyst, Delete". "Ask the analyst" puts the IDs into the memory store and opens P16. Delete asks once for all and works one by one; the result names each document that was not deleted. **After each deletion the page works out `last` again** (03, section 6), because the first one can make the second one the last of its scan. If the original goes too and the person was not told so, the page asks before this call: "This is the last document of the scan. The original scan is deleted too." ("Das ist das letzte Dokument des Scans. Der Original-Scan wird auch gelöscht.") When the person chose all documents of a scan, the first question can already say it. The page never deletes more than the person was told.

**Change details (side panel):** name, type, year, person, issuer. Hint at year: "The year that the paper is for, not the date of the scan." "This paper belongs to no year" is a choice of its own. `PATCH /api/documents/{documentId}`.

**Upload panel** (right side on desktop, full page on a phone)

1. Limits, always visible: "PDF, JPEG, PNG. Max 50 MB and 200 pages per file, 100 files at once." Numbers come from `GET /api/public-config`.
2. Drop area with the button "Choose files"; on touch devices also "Take a photo" (`accept="image/jpeg,image/png"`, `capture="environment"`) with the hint "One photo is one page. Scan a letter with several pages to one PDF."
3. One line about AI: "Values are read by (provider) in (country)", or "Without AI consent the app reads only the text. Add consent". The link opens `D-AI-CONSENT` for `READ_UPLOADS`.
4. File list: name, size, progress, state, one reason if refused, "Remove". A file that the service has stored has "Delete" (de: "Löschen") under its state, in place of "Remove". It opens `D-DELETE` for its upload. The panel has only the ID of the upload, so the dialog first reads from the service what would go.
5. Sum line: "0 of 0 sent. 0 not sent." and the time estimate. The reference says "refused"; "not sent" are the words of the row, and they do not sound like a fault of the person.

Checks in the browser before the first request: number of files, size, not empty, first bytes are PDF, JPEG or PNG. A refused file stays in the list with its reason and does not stop the others. HEIC gets its own text: "This is a HEIC photo. Send a PDF or a JPEG." On a device with the button "Take a photo": "This is a HEIC photo. Take the photo with "Take a photo" on this page, or send a PDF or a JPEG." The reference says "Set the camera to JPEG", but not each phone has a setting with this name. An empty file: "This file is empty." With more files than L13 in one choice, none is taken, and the limit stands at the top. A drop without a file, for example of only a folder, takes nothing, and the top says: "Nothing was taken. Only files can be put here, no folders." (de: "Nichts wurde übernommen. Hier sind nur Dateien möglich, keine Ordner.") A folder beside files is left out without a word. If the vault locks while the device still reads the first bytes, none of these files is taken. The codes `file_empty`, `file_heic` and `file_changed` are only of the page.

```mermaid
stateDiagram-v2
  [*] --> Chosen
  Chosen --> Refused: check in the browser
  Chosen --> Waiting: more than 3 at the same time
  Chosen --> Sending: POST /api/uploads, then PUT content
  Waiting --> Sending
  Sending --> Refused: 413, 422
  Sending --> Lost: no connection
  Lost --> Sending: PUT again
  Sending --> Stored
  Stored --> Reading: SCAN, OCR
  Reading --> Decision: split found
  Decision --> Reading: decided
  Reading --> Ready: READ
  Reading --> Failed: failure code
  Reading --> Blocked: virus_found
```

**Time estimate (FR-34):** the rule is in [05](05-documents-and-search.md), section 3.7: measured time per page, and no estimate with fewer than 3 finished jobs. Text: "0 of 0 pages, about 0 min left". Before this: "The time is shown after the first files." If the estimate goes past the end of the session: "Your vault locks at 00:00. About 0 files will wait until you unlock again."

**If the vault locks during an upload:** running files are stopped. The unlock page says "0 files wait to be sent. They go on after the unlock." (de: "0 Dateien warten auf das Senden. Nach dem Entsperren geht es weiter.") For one file: "1 file waits to be sent. It goes on after the unlock." Only the tab that holds the files says it, and it names no file. After the unlock they go on by themselves, if the tab was not loaded again. After a reload: "The upload was stopped. Choose the files again."

**First form of the list (artyomsv/scrivener#276).** The service gives the default order and no filter, no counts and no values yet (part 03, section 10). So the page shows only what works:

- Columns: name, state and upload time. The state is the reading state with the words of section 6.5; a failed reading has its reason only in the in-work line, because only the upload has the code. No type, year, person, issuer or check state, no filter, no sort and no checkbox. The name is no link until P06 exists.
- 50 rows per page. `page` in the address is the only parameter; a text that is no whole number from 1 on is the first page. The end of the list comes from `total`, never from a short page.
- In-work line: "In work (0): 0 is read now, 0 wait, 0 failed, 0 need your decision, 0 cannot be read", only with the kinds that are there. `STORED` waits, `READING` is read now, `FAILED` and `BLOCKED` failed, `SPLIT_REVIEW` needs a decision. An upload that is `RECEIVING` is not counted: the upload panel shows it, and the service deletes one without content by itself (L18). The line opens the names and states of these files. A file that waits, that failed, that has a virus or that does not open has the button "Delete" at the end of its row, which opens `D-DELETE` for the upload. A file that is read now, or that waits for a decision, has none here. "Read again" has no path yet.
- Row menu: "Rename", "Download original" and, below a line, "Delete", which opens `D-DELETE` (section 14.6). A document whose file has a virus (`BLOCKED`) or is still on its way has no "Download original". A document that does not open has only "Delete". "Delete" is missing only if the service did not say `sharesUpload`: then the dialog could not say whether the file goes too, and the page guesses nothing.
- **Rename (side panel):** one field for the name, 1 to 200 characters. After `version_conflict` the page reads its page of the list again. An upload or a deletion on another device can have moved the document: if it is not there, the page reads the other pages of the list, the nearest one first, until it finds the document. It does not ask for the one document, because that would write `DOCUMENT_OPENED` (part 03, section 10). The form then shows "The name is now "TEST-letter"." (de: "Der Name ist jetzt «TEST-letter».") with "Save again to use your name, or cancel to keep this one." (de: "Speichern Sie noch einmal, um Ihren Namen zu verwenden, oder brechen Sie ab, um diesen zu behalten."), keeps the typed name, and sends the new version only with the next press. So both names are on the page, as in `D-CONFLICT`, which comes with the other fields (E21). If no page of the list has the document, it is gone, and the form says `not_found`. A document that moves a second time during this read can be missed: then the form says `not_found` for a document that exists, and a new press on "Save" reads again. The page reads at most 20 other pages for one document, which are 1,000 documents around the page on the screen: the pages come one after the other, and the service limits the requests of one second (AP14). If the document is on none of them and more pages are left, nobody knows where it is. Then the form says `version_conflict` without the other name and never "gone", and the person closes it and looks in the list.
- **Download original:** the page reads the file into its memory and saves it with the name of the document and the ending of its type (`.pdf`, `.jpg`, `.png`), if the name does not end with it already. The name is in no address and in no header. The `blob:` address is given back 10 seconds (T) after the press, or at a lock. One original at a time.
- Empty state: the drop area of the upload panel stands in the page, and the button "Upload documents" is not there. The chosen files open the panel.

**Calls:** `POST /api/documents/query`, `PATCH` and `DELETE /api/documents/{documentId}`, `GET .../content`, `GET /api/uploads`, `GET /api/uploads/{uploadId}`, `POST /api/uploads`, `PUT .../content`, `POST .../read`, `DELETE /api/uploads/{uploadId}`, `GET /api/consents`, `GET /api/ai/providers`.

| State                                                                                                              | Display                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| ------------------------------------------------------------------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Empty                                                                                                              | "No documents yet." Button "Upload documents", hint about earlier years (FR-33)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| No match                                                                                                           | "No document matches these filters." Button "Clear all"                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| Loading                                                                                                            | 10 grey rows; when the page changes, the old rows stay                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| Waiting                                                                                                            | In-work line: "0 files wait. They continue while your vault is open."                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| Failed                                                                                                             | In-work line opens the list with reasons (section 18.2), "Read again", "Delete"                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| Index is built after the unlock (`service_unavailable`)                                                            | "Your documents are being prepared." The page asks again by `Retry-After`. It never shows a list with holes                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| `vault_full`                                                                                                       | The service says this when this one file does not fit; a smaller one can still fit. So nothing calls the vault full. In the row of the file: "This file does not fit into your vault any more." (de: "Diese Datei passt nicht mehr in Ihren Tresor.") At the top of the upload panel: "A file does not fit into your vault any more." (de: "Eine Datei passt nicht mehr in Ihren Tresor.") The service names no number, so the page names none. The general text of the code (section 18) sends the person to delete and export. The app has no export yet, so P05 does not use it until P26 exists                                                             |
| More files than L13 in one choice                                                                                  | At the top of the upload panel, with the limit: "Max 0 files at once. No file was taken." The page checks this itself                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| `too_many_files` of the service: more than L13 uploads of the user are announced and not finished                  | In the row of the file: "Too many of your files are still on their way. Choose this file again later." (de: "Zu viele Ihrer Dateien sind noch unterwegs. Wählen Sie diese Datei später noch einmal.") The general text of the code names the limit of one choice, which this file did not break                                                                                                                                                                                                                                                                                                                                                                 |
| A file waits for room in the vault (`too_many_requests` with a `Retry-After` of more than 30 seconds, section 3.5) | In the row of the file: "Not sent yet. The storage frees space. The page tries again in about 0 minutes. Keep it open." (de: "Noch nicht gesendet. Der Speicher wird gerade frei. Die Seite versucht es in etwa 0 Minuten wieder. Lassen Sie sie offen.") The minutes are those of the real wait, rounded up: `Retry-After`, or the own pause of the queue (section 3.5) if it is longer. The text names the whole wait and does not count down. The wait can be an hour, and the same answer can come again with a new time. With a shorter `Retry-After` or without one, the row names no time: "Not sent yet. The page tries again by itself. Keep it open." |
| Document with `contentDamaged`                                                                                     | In place of the name: "This document cannot be read. The other documents are not affected. Contact the operator." (de: "Dieses Dokument ist nicht lesbar. Die anderen Dokumente sind nicht betroffen. Wenden Sie sich an den Betreiber.") Its state is a dash, and its menu has only "Delete"                                                                                                                                                                                                                                                                                                                                                                   |
| Only the upload of a document has `contentDamaged`                                                                 | The document keeps its name. In place of the state: "This file cannot be read. The other files are not affected. Contact the operator." (de: "Diese Datei ist nicht lesbar. Die anderen Dateien sind nicht betroffen. Wenden Sie sich an den Betreiber.") The same text stands for such an upload in the in-work line, which counts it as "cannot be read". The menu of the row has only "Delete": the service changes no document whose upload does not open, but it deletes it                                                                                                                                                                                |
| Document or upload with `oldKeyMissing`                                                                            | It is not damaged. In place of the name: "This document cannot be read now. Nothing was deleted. Contact the operator." (de: "Dieses Dokument kann im Moment nicht gelesen werden. Es wurde nichts gelöscht. Wenden Sie sich an den Betreiber.") For the file: "This file cannot be read now. Nothing was deleted. Contact the operator." (de: "Diese Datei kann im Moment nicht gelesen werden. Es wurde nichts gelöscht. Wenden Sie sich an den Betreiber.") The menu of the row has only "Delete", so nobody writes over it. `D-DELETE` warns before the press (section 14.6)                                                                                |
| A page of the list without items while `total` is not 0                                                            | "This page of the list has no documents." (de: "Diese Seite der Liste hat keine Dokumente.") with "Load again", and the pager stays. It is not the empty state                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| The uploads in work cannot be read                                                                                 | In place of the in-work line: "The files in work cannot be shown now." (de: "Die Dateien in Arbeit können im Moment nicht angezeigt werden.") The list stays                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| An original is on its way, or it did not come                                                                      | Above the list: "The original is loaded. It is saved when it is complete." (de: "Das Original wird geladen. Es wird gespeichert, sobald es vollständig ist.") After a fault: "The original was not saved." (de: "Das Original wurde nicht gespeichert.") with the text of the code                                                                                                                                                                                                                                                                                                                                                                              |
| Error, locked                                                                                                      | Common                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |

**Phone:** cards instead of a table: name, type and year, state. Filters open as a full page with "Show 0 documents". "Upload" is a fixed button above the bottom navigation. **Keyboard:** the table is a real table; the name is a link; the drop area is a button and never the only way.

### P06 Document, `/documents/:documentId` (FR-22, FR-24, FR-26 to FR-28, FR-32)

**Purpose:** compare the paper with the values and confirm each value. This is the most important page.

```text
Desktop
+------------------------------------------------------------------------+
| < Documents   TEST-letter.pdf  (type)  1970  TEST-A        [... menu]  |
| 0 of 0 values checked  [progress]              [Next document to check]|
+--------------------------------------+---------------------------------+
| [Image] [Text]     Page 1 of 1       | Values           [Add a value]  |
| - 100% +  Fit  Rotate                | ( ) To check  ( ) All           |
| +----------------------------------+ | ------------------------------- |
| |                                  | | (field name)                    |
| |    page image                    | |  CHF 0.01      (?) unclear      |
| |          [====] mark             | |  Page 1        [Check][Correct] |
| |                                  | | ------------------------------- |
| |                                  | | (field name)                    |
| +----------------------------------+ |  CHF 0.01      (v) checked      |
+--------------------------------------+---------------------------------+
```

The line between the panes can be moved with pointer and keys. Its place is saved (`docvault.layout`).

**Left, `PageViewer`:** image of the page, zoom 50 to 400%, fit width, rotate, page numbers. The marks are an SVG over the image with places from 0 to 1. The mark of the chosen value is strong, the others are thin. The tab "Text" shows the text of the page as real text. It is the accessible form of the image. A page number shows both counts if they differ: "Page 1 of 1 (page 3 of the scan)".

**Right, top: details.** Type, year, person and issuer have the same states as a value and are checked like one, because a wrong year puts a right amount into the wrong return. "Check" and "Correct" both use `PATCH /api/documents/{documentId}`. Person is hidden if the household has one person.

**Right, value list:** one item per value.

| Part of an item | Content                                                                                                                                          |
| --------------- | ------------------------------------------------------------------------------------------------------------------------------------------------ |
| Name            | Name from the pack in the UI language, below it the official German name                                                                         |
| Content         | Amount, date or text. `—` if empty                                                                                                               |
| State           | Icon and word by the table below                                                                                                                 |
| Place           | "Page 1". Click or Enter shows the place. No place: "No place found on the page"                                                                 |
| Hints           | "A new reading differs: CHF 0.01", "Corrected by you", "Year before: CHF 0.01" with its state                                                    |
| Actions         | Check, Correct, Not a value (dismiss, can be taken back), History. A calculated value has only "Show calculation"; it changes through its inputs |

| State        | en                  | de                       | Icon    |
| ------------ | ------------------- | ------------------------ | ------- |
| `MACHINE`    | read by machine     | maschinell gelesen       | `scan`  |
| `UNCLEAR`    | unclear             | unklar                   | `help`  |
| `CALCULATED` | calculated          | berechnet                | `sum`   |
| `CHECKED`    | checked by a person | von einer Person geprüft | `check` |

**Order:** as in [05](05-documents-and-search.md), section 10: `UNCLEAR`, fields without a value, open differences, machine values that are key amounts, other machine values, calculated, checked. The filter "To check" is on when there is something to check. After "Check", the focus goes to the next value to check. The item stays in its place until the page is loaded again, so the list does not jump.

**Check:** the button is active only when the place of the value is on the screen, or when the item says that there is no place.

**Correct:** the content changes to a field of the right type with the old value. A click on a word in the image takes its text and its place. Typing is always possible. "Save" sets `CHECKED`. The machine value stays in the history.

**Saving:** all changes of one document go one after the other in a small queue, because all values of a document share one version. The next change uses the version of the last answer. An item shows "Saving..." until the server confirms. It never shows "checked" before that. On `version_conflict` the queue stops and the page reads the values again. If the value of this action did not change, the page repeats the action once. Else `D-CONFLICT` opens.

**Page menu:** Change details, Download original, Read values again (needs consent; "Checked values stay"), Read the text again, Split (if the upload has more than one page), Delete.

**Duplicate bar:** "This may be the same paper as TEST-letter.pdf (same file | same number, issuer and amount)." Buttons "Show both" (two images side by side, on a phone one below the other), "Same paper", "Not a duplicate". Nothing is deleted by itself. While the question is open, or after "Same paper", the later document does not count in the year; the bar says so. After "Same paper" it offers "Delete this copy". For an equal file, reading starts only after "Not a duplicate".

**Calls:** `GET /api/documents/{documentId}`, `.../values`, `.../pages/{page}/image` and `/text`, `POST` and `PUT .../values`, `.../history`, `.../extraction`, `.../duplicate-decision`, `PATCH`, `DELETE`.

| State                                                 | Display                                                                                                    |
| ----------------------------------------------------- | ---------------------------------------------------------------------------------------------------------- |
| Loading                                               | Image and values load on their own. The next page image is loaded early                                    |
| Still reading                                         | Left: "The page images are not ready." Right: `JobState`. "Download original" works                        |
| Partial: no consent                                   | "The text is read. Values are read only with your AI consent." Buttons "Add consent", "Add values by hand" |
| Partial: text only                                    | "No values were found." Button "Add a value"                                                               |
| Failed                                                | Reason, "Read again", "Download original", "Add a value"                                                   |
| Blocked                                               | No image, no download. "Virus found." Button "Delete"                                                      |
| All checked                                           | "All values are checked." Button "Next document to check"                                                  |
| Page image missing, or `drawn` of the page is `false` | In the viewer only: "This page cannot be shown." The values work                                           |
| Locked, error, not found                              | Common                                                                                                     |

**Phone:** the page shows the image and the values one below the other (NFR-65). The image takes max 45% of the height and stays visible while the values scroll. If a value is chosen, the image zooms to its place. The bar with "Check" and "Correct" is at the bottom.

**Keyboard,** only while the focus is in the value list, so WCAG 2.1.4 is kept:

| Key                                                      | Action                                    |
| -------------------------------------------------------- | ----------------------------------------- |
| Up, Down                                                 | Previous or next value, the image follows |
| Enter                                                    | Check and go to the next one              |
| E                                                        | Correct                                   |
| D                                                        | Not a value                               |
| H                                                        | History                                   |
| Escape                                                   | Leave the edit field without saving       |
| In the viewer: `+`, `-`, `0`, arrows, Page Up, Page Down | Zoom, fit, move, page                     |

The list shows a line "Keys: Enter check, E correct ..." that can be hidden.

### P07 Split, `/uploads/:uploadId/split` (FR-25)

**Purpose:** approve or change how a scan is split into documents.

```text
+------------------------------------------------------------------------+
| h1 Split this scan          "The original stays as it is."             |
| Document 1: pages 1-1  (type)   | Document 2: pages 2-2  (type)        |
| +------+ | cut | +------+                                              |
| | pg 1 | |  x  | | pg 2 |        ...                                   |
| +------+ |     | +------+                                              |
| [Do not split]                             [Approve: 0 documents]      |
+------------------------------------------------------------------------+
```

- The pages are in a row of groups. Between two pages there is a button "Cut here" or "Remove the cut". Each group shows the proposed type or "Type not known". The type is changed later in P06.
- Page ranges are without gaps and overlaps by design, because only cuts exist. An empty page stays with the paper before it. Mixed pages (1, 3 and 2, 4) cannot be described: "Scan these papers again, one after the other."
- A large view of one page opens in the viewer.
- The proposal of the AI is marked "Proposed by AI". Each change of the user takes the mark away.
- The page images come from the document that holds the page (`documentIds` of the upload). Only visible pages are loaded, max 6 at the same time, and shown small.

**Calls:** `GET /api/uploads/{uploadId}`, `GET .../split-plan`, page images, `POST .../split-plan/decision` with the version.

| State                                        | Display                                                                                                |
| -------------------------------------------- | ------------------------------------------------------------------------------------------------------ |
| Loading                                      | Grey pages with numbers                                                                                |
| Waiting                                      | "The proposal is not ready." `JobState`                                                                |
| No proposal (no AI consent, or one document) | The page starts with one group. The user can set cuts by hand                                          |
| Only one page                                | "A file with one page cannot be split." Link to the document                                           |
| Decided already                              | "You decided this on 1970-01-01. You can change it as long as no value of these documents is checked." |
| `state_conflict`                             | "This cannot change any more, because a value of (document) is checked or used in a frozen return."    |
| `version_conflict`                           | "The split was decided in another window." Load again                                                  |
| Sent                                         | "0 documents were made. The values are read now." Goes to P05                                          |

**Phone:** pages one below the other, cuts are full-width buttons between them. **Keyboard:** arrows move between pages and cuts, Enter sets or removes a cut, each group is announced as "Document 1, pages 1 to 1".

### P08 Search, `/search` (FR-40 to FR-42)

**Purpose:** find words in all documents.

**Content:** search field (focus at start, max 200 characters), the same filters as P05, number of hits, hit list. A hit has: document name, type, year, "page 1", and a text part with the marked word (`<mark>`). The hits are grouped by document, max 3 pages each, with "0 more pages". Hint under the field: "Parts of words and ae for ä work. All words must be on the same page. Use quotes for an exact phrase."

**Behaviour:** the search starts 300 ms (T) after the last key or with Enter, from 2 characters. A new search cancels the old one. `POST /api/search`, the text is in the body. The search text is only in the memory store: Back shows the search again, a lock or reload clears it. A click on a hit puts the places into the memory store and opens P06 at `?page=`; P06 marks the hits and shows "Hit 1 of 1" with next and previous.

| State                                              | Display                                                                                                                        |
| -------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------ |
| Before the first search                            | Empty list, 2 sentences of help. No list of old searches                                                                       |
| No hit                                             | "Nothing found for this text." Ideas: fewer words, clear filters. "0 documents are not read yet", with a link, if this is true |
| Loading                                            | Old hits stay, a small sign in the field. "0 results" is announced after the answer                                            |
| Partial (`complete: false`)                        | "The index is built again: 0 of 0 pages. Some hits can be missing."                                                            |
| Text too long (200 characters or 10 words, see 05) | "Use fewer words."                                                                                                             |
| Error, locked                                      | Common                                                                                                                         |

**Phone:** filters behind a button. **Keyboard:** `Ctrl+K` opens this page from everywhere; Down goes from the field to the first hit.

---

## 9. Years and return

Content and rules of the pack: [07](07-tax-pack-zurich.md). The core draws it from data and knows no tax word.

### P09 Years, `/years` (FR-10, FR-33)

**Purpose:** list of all years, also earlier ones.

**Content:** a table: year; support ("Full" or "Archive only: read, searchable, for comparison"); documents; values to check; missing papers; state of the return (`DRAFT`, `READY`, `FROZEN` or `—`) with filing date. Buttons "Add a year" (number field in a side panel, `POST /api/periods`) and "Compare years" (P15, S). Row menu: Delete year (`D-DELETE`).

| State                      | Display                                                                                                                                                                                                                                                                                              |
| -------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Empty                      | "No year yet. A year is added when you confirm the year of a document, or you add it here."                                                                                                                                                                                                          |
| `contentDamaged`           | In place of the year: "This year cannot be read." The row has no numbers and no link, and it is the last one. Below the table: "The other years are not affected. Contact the operator."                                                                                                             |
| `oldKeyMissing`            | In place of the year: "This year cannot be read now. Nothing was deleted. Contact the operator." ("Dieses Jahr kann im Moment nicht gelesen werden. Es wurde nichts gelöscht. Wenden Sie sich an den Betreiber.") The row has no numbers and no link, and it stands with the last ones. Delete stays |
| `NOT_SUPPORTED` year typed | `year_not_supported`: "The app cannot prepare a return for this year." There is no "Add as archive": a year with `ARCHIVE_ONLY` is added directly with "Add"                                                                                                                                         |
| Others                     | Common                                                                                                                                                                                                                                                                                               |

A year appears only after a person confirmed the year of a document or added it here. A year that only a machine read makes no row (see 05, section 17).

**Phone:** cards with year, state, two numbers.

### P10 Year overview, `/years/:periodId` (FR-66, FR-87)

**Purpose:** the state of one year at one look.

**Content**

1. Heading: the year. This is page content; the page title is only "Year".
2. Tabs as links: Overview, Checklist, Fill guide, Attachments.
3. Note, always visible: "This is not a tax calculation. Totals use only checked values."
4. One block per `OverviewSection` (for example income, deductions, wealth, debts): name, total or `—`, button "Show values". The open block lists each value: field, person, document, amount, state. An unchecked value is in the list with its mark, is **not** in the total, and the block says "0 values are not checked and not included".
5. Open items: values to check, missing papers, findings of the pack (large change, possible deduction), open questions. Each is a link to the place where it is solved.
6. State of the return with the next button: "Create the return", "Open the fill guide", "Freeze the filed copy" or "Show the frozen copy".
7. Button "Year analysis" opens the flow of P16 with this year.

**Calls:** `GET /api/periods/{periodId}`, `.../overview`, `.../checklist`, `POST .../filing`.

| State           | Display                                                                                  |
| --------------- | ---------------------------------------------------------------------------------------- |
| Empty           | "No document for this year." Button "Upload documents"                                   |
| No earlier year | "There is no earlier year in your vault. Changes cannot be shown." (FR-66)               |
| Archive only    | No fill guide tab; "The app can show and compare this year, but not prepare its return." |
| Partial         | "0 documents of this year are still read." The numbers can change                        |
| Frozen          | Bar "Filed on 1970-01-01. You see the live data. Show the frozen copy."                  |

**Phone:** tabs scroll sideways; blocks are closed at first, with name and total. **Numbers:** right aligned, digits of the same width, currency once per column.

### P11 Checklist, `/years/:periodId/checklist` (FR-30)

**Content:** heading with "0 of 0 papers are here". Groups in this order: Missing, To check, Here, Not needed. An item: icon and word of the state, name from the pack, mark "Was here last year", documents as links, person if it matters. `salary_again` stands under `salary` of the same person, and `bank_again` under `bank`, as one entry with the name of the employer or the bank, so one missing paper is not shown and counted as two. Its text says that no paper with this name was found, not that the paper is surely missing: a paper without an issuer can be the one. Actions: "Upload" (opens the panel), "Not needed", "Needed again". If `openDuplicates` is not 0: "0 papers are not counted, because you must decide if they are duplicates", with a link to P05. If `documentsWithoutType` is not 0: "0 papers are not counted, because their type is not known", with a link to P05 with the filter "no type". If `documentsWithoutYear` is not 0: "0 papers of your vault are in no year, because their year is not known", with a link to P05 with the filter "no year". The same three lines stand on P10 and P12.

**Calls:** `GET .../checklist`, `PATCH .../checklist`.

| State           | Display                                                                |
| --------------- | ---------------------------------------------------------------------- |
| No earlier year | "This is the standard list. There is no earlier year to compare with." |
| All here        | "All papers of the list are here." Button "Open the fill guide"        |
| Partial         | "0 files are not read yet. They can change this list."                 |

**Phone:** same list; actions in the item menu.

### P12 Fill guide, `/years/:periodId/return` (FR-80, FR-81, FR-89)

**Purpose:** show for each field of the Zurich return what to type, how it is calculated and where it comes from. The user types it in ZHprivateTax.

```text
Desktop
+------------------------------------------------------------------------+
| h1 Fill guide      Working paper, not a tax form     0 of 0 ready      |
+----------------+-------------------------------+-----------------------+
| Sections       | (section name)                | (field name)          |
| (name) 0/0     | No.  Field        Amount State| CHF 0.01     [Copy]   |
| (name) 0/0     | 1    (name)    CHF 0.01 Ready | Calculation           |
|                | 2    (name)      —     Check  |  CHF 0.00 + CHF 0.01  |
|                |                               | Values: 2 documents   |
|                |                               | Source: (title), p. 1 |
|                |                               | My entry   [Change]   |
+----------------+-------------------------------+-----------------------+
| [Attachments]                          [Freeze the filed copy]         |
+------------------------------------------------------------------------+
```

| Field state      | en / de                                                          | Display                                                                                                                 |
| ---------------- | ---------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------- |
| `EMPTY`          | nothing to fill / nichts auszufüllen                             | `—`. Can take an own entry                                                                                              |
| `NEEDS_CHECK`    | check first / zuerst prüfen                                      | The amount is visible but marked. **No Copy button.** Link "Check 0 values" to P06                                      |
| `READY`          | ready / bereit                                                   | Amount, Copy                                                                                                            |
| `IMPORT_IN_FORM` | import the PDF in ZHprivateTax / PDF in ZHprivateTax importieren | "Import this PDF in ZHprivateTax. Do not type the lines." Download of the unchanged original, and the totals to compare |
| `NOT_SUPPORTED`  | not supported / nicht unterstützt                                | "The app does not know this field. Fill it in yourself."                                                                |

- The field name is the official German name first, with an explanation in the UI language below.
- **Calculation** (`CalculationView`): each step on one line: name, numbers, sign, result. Each number is a link to its value or to the constant with its source.
- **Source:** publisher, title, year, and the place of the constant in it (`place`, for example a printed page number). Opens P20 at the start of the source (README, section 16, rule 22).
- **My entry:** amount or text and a note (max 4,000 characters). It is marked "Your entry" and shows the calculated number beside it. `PATCH /api/filings/{filingId}`.
- **Two columns:** some lines have an amount for state tax and one for federal tax. They stand side by side with the words above them; on a phone one below the other. So the pack brings its own return page (07, section 20).
- **Questions without a paper** (07, section 4.2), for example the way to work: a block at the top of each section with yes/no, number, money and choice fields. Each question has a help text. A missing answer keeps its lines at `NEEDS_CHECK` with the link "Answer 0 questions". "I have nothing else to declare here" is a checkbox at the end of a part; without it, the total of this part shows `—`.
- **Totals** say: "ZHprivateTax calculates this itself. Use it to compare."
- The download of `IMPORT_IN_FORM` is off if the original file also holds other papers: "Upload the bank file alone, or take the file from your online banking."
- **Copy** copies only the number, without `CHF` and without `'`. What ZHprivateTax accepts: not verified, see 07. Hint, shown once per visit: "Other programs can read the clipboard."
- **Freeze** opens a side panel in 3 steps: 1. filing date (not in the future) and receipt document (optional, chosen from the vault); 2. a short list of the totals; 3. "The copy never changes. You can delete it only as a whole. You say that this was filed; the app cannot prove it." The button "Freeze the filed copy" is off with a reason until the return is `READY`. `POST /api/filings/{filingId}/freeze`, then P14.

If the pack brings a `returnPage`, this page is replaced by it. It must show the same fields, states and the note "Working paper, not a tax form".

**Calls:** `GET /api/periods/{periodId}`, `POST .../filing`, `GET /api/filings/{filingId}`, `.../guide`.

| State                                            | Display                                                                                                                                              |
| ------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| No return yet                                    | "Create the fill guide for this year." Button                                                                                                        |
| Year not supported                               | "A fill guide exists only for years that the app supports: (list)."                                                                                  |
| All ready                                        | "All fields are ready." Primary button "Attachments"                                                                                                 |
| `values_not_checked`                             | Jumps to the first field with `NEEDS_CHECK`                                                                                                          |
| Changed after freezing                           | "Changed after filing. The frozen copy of 1970-01-01 is not changed." Link to the copy, button "Freeze again" when `READY`. This makes a second copy |
| Locked while the user types in the other program | After the unlock, the page opens at the same section and field                                                                                       |

**Phone:** list of sections, then fields, then one field per page with "Previous" and "Next". Hint: "This page is easier to use on a computer." **Keyboard:** Up and Down move between fields, `C` copies (only with the focus in the field list), `Ctrl+Right` goes to the next section.

### P13 Attachments, `/years/:periodId/return/attachments` (FR-82)

**Content:** list of papers that the canton asks for: name, needed or optional, documents as links, state "here" or "missing". Each document: "Download original". Text: "Hand in the original files. The app does not send anything. ZHprivateTax decides which papers it needs." Lists that the form asks for (for example childcare) are shown as a table with date, receiver, amount and document, the total, "Print" and the note "Working paper". The rows are `rows` of the attachment. A row without a receiver shows the text of its `nameKey` there; what is missing shows `—`. Below the table: "0 amounts in this list are not checked", counted from `needsCheck`. **Call:** `GET /api/filings/{filingId}/attachments`.

States: "No attachment is needed." / missing needed papers at the top with "Upload" / common.

### P14 Frozen return, `/frozen/:frozenFilingId` (FR-83, FR-10)

**Content:** bar "Frozen copy, filed on 1970-01-01. It never changes."; receipt document; the fields as in P12 but without actions, with the amounts, calculations and sources of that day; version of the pack; if the filed return is a document of the vault: a list of amounts that differ from it; menu "Delete this frozen copy". The names of fields, steps, notes and own entries come only from the copy (`originalName`, `texts`, `name`). They are German in both UI languages, and the page never asks the pack for a text. The source of a constant shows its `place` from the copy. **Calls:** `GET` and `DELETE /api/frozen-filings/{frozenFilingId}`.

States: a document that was deleted later shows "The document was deleted. The value stays in this copy." / common.

### P15 Compare years, `/years/compare` (S, FR-88)

**Content:** choice of 2 to 5 years (T), table with one row per section of the overview and one column per year, the origin of each number ("from papers", "from the filed return", "from the tax decision"), and the change to the year before as amount and percent. Only checked values are counted; the head of each year shows how many values are not checked. Large changes carry the word "large change". `POST /api/periods/compare`. The chosen years are in the memory store, not in the URL. Less than 2 years: "Add an earlier year to compare."

**Phone:** one year pair at a time, with a choice for the pair.

---

## 10. Analyst and questions

Agent, checker and consent texts: [06](06-ai-analyst.md).

### P16 Analyst, `/analyst` (FR-60, FR-64, FR-66, FR-92, NFR-32)

**Purpose:** ask one question or start a year analysis, and find old answers.

**Content**

1. Note, always visible: "You talk to an AI. It reads only the documents that you approve. It can be wrong. It is not tax advice."
2. Two choices: "Ask a question" and "Analyse a year".
3. Question: text field (max 4,000 characters) and year. Year analysis: the year and an optional note, with the text "The app itself finds missing papers and large changes. The AI explains them."
4. Button "Choose documents". Nothing is sent to the AI at this point.
5. Cost line: "0% of CHF 20.00 used this month."
6. List of runs: question (first line), year, date, state, "Delete".

```mermaid
flowchart TD
  Q[Question and year] --> PV[POST /api/agent/runs/preview]
  PV --> A[D-RUN-APPROVAL: documents, provider, country, max cost]
  A -- change documents --> A
  A --> C{Active consent ANALYST?}
  C -- no --> AC[D-AI-CONSENT with fresh check] --> S
  C -- yes --> S[POST /api/agent/runs]
  S --> P17[P17: progress]
  P17 --> R{Result}
  R --> ANS[ANSWERED: statements, citations, proposals]
  R --> UNK[UNKNOWN: I do not know]
  R --> REF[REFUSED: the checker stopped the answer]
  R --> FAI[FAILED: reason, try again]
```

| State                  | Display                                                                                                                      |
| ---------------------- | ---------------------------------------------------------------------------------------------------------------------------- |
| Empty                  | Three example questions without personal data, for example "Which papers are missing for this year?" A click fills the field |
| No documents           | "Upload documents first."                                                                                                    |
| `ai_limit_reached`     | "The monthly limit is reached. No AI call starts before (date)." Link to P25. The button is off with this reason             |
| 80% of the limit       | Notice with the numbers                                                                                                      |
| AI cost not readable   | "The cost cannot be read at the moment. No AI call starts."                                                                  |
| No provider configured | "The operator has not set up an AI provider."                                                                                |
| Preview is made        | Button "Looking for documents..."                                                                                            |
| Locked, error          | Common. A lock deletes the typed question; `D-LOCK-WARNING` says so                                                          |

**Phone:** the form first, then the list. **Keyboard:** Enter makes a new line; `Ctrl+Enter` goes on.

### P17 Run and answer, `/analyst/:runId` (FR-60 to FR-66, FR-32)

**While it runs.** The sandbox sends nothing readable before the end, so the page cannot show what the agent reads or thinks. It shows the true steps:

| Step | Text                                  | From                       |
| ---- | ------------------------------------- | -------------------------- |
| 1    | Waits for a free place                | Job `QUEUED`               |
| 2    | A separate closed environment starts  | `STARTING`                 |
| 3    | The analyst works, 0 min (max 30 min) | `RUNNING`                  |
| 4    | The app checks citations and amounts  | `RESULT_STORED` and intake |
| 5    | Answer                                | `DONE`                     |

Buttons: "Stop", "Back to the list" ("You can leave this page."). If the vault locks in step 1 or 2: "Waits for unlock". In step 3: "It can finish, and the answer waits for your unlock." The time runs without a percentage bar.

**Answer, desktop**

```text
+------------------------------------------------------------------------+
| Question (text), year, date              Made by AI   [Delete]         |
+--------------------------------------+---------------------------------+
| Rule     (statement text)        [1] | [1] Source                      |
| Amount   CHF 0.01  (v) checked   [2] |  (publisher, title, year, page) |
| Explain  (statement text)            |  "(quote in German)"            |
| Unknown  I do not know: (what)       |  (Explanation in your language) |
|                                      |  [Open the source]              |
| What this check proves ...           | [2] Value                       |
|                                      |  TEST-letter.pdf, page 1 [Open] |
+--------------------------------------+---------------------------------+
| Proposals (0)   one card per proposal: what, now -> new, Accept Reject |
| Used: 0 documents, provider, model, corpus release, cost               |
+------------------------------------------------------------------------+
```

- Each statement carries its type as a word: Rule, Amount, Explanation, Unknown.
- **Rule:** at least one citation. **Amount:** a link to the value or to `CalculationView`. An unchecked value has its mark and the text "No person has checked this value".
- The text of an answer is plain text with paragraphs and lists. No images, no HTML, no free links. Links exist only to our own documents and approved sources, and the app makes them from IDs.
- **Year analysis:** the findings that the app itself made stand first, marked "Found by the app". The statements of the AI stand below. If the AI part fails, the findings are still there.
- Other warnings above the answer: a value is not checked; a value changed since this answer; a newer version of a source exists.
- Text of the check, always at the end: "The app checked that each quote is in the official source and that each amount comes from your values. This does not prove that the law is read correctly."
- **Withdrawn source:** bar above the answer: "Source [1] was withdrawn on 1970-01-01. Do not use this answer without a new check."
- **Proposal card:** target, value now, new value, reason. For a value also the page image with the marked place; "Accept" is active only after this image was shown. "Accept", "Reject". `POST /api/proposals/{proposalId}/decision` with the version. There is no "Accept all". What "Accept" does for each kind: [06](06-ai-analyst.md), section 14.
- Buttons: "Save as open question", "Ask again" (a new run with the same text and a new approval).

| State               | Display                                                                                                                                                                                                                                                                                    |
| ------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `UNKNOWN`           | "I do not know. No official source in the library answers this." Button "Save as open question"                                                                                                                                                                                            |
| `REFUSED`           | "The app blocked this answer, because a check failed." Reason by group: `SOURCE` "A quote or its source could not be proven", `AMOUNT` "An amount could not be proven", `FORMAT` "The answer had a wrong form". The answer is not shown. Button "Ask again". The cost is charged and shown |
| `FAILED`            | Text by failure code, "Try again" if permitted                                                                                                                                                                                                                                             |
| `CANCELLED`         | "You stopped this run." The cost until then                                                                                                                                                                                                                                                |
| Proposal `OUTDATED` | "The value changed since this proposal." Only "Remove"                                                                                                                                                                                                                                     |
| Partial             | Old run whose documents were deleted: the citation says "Document deleted"                                                                                                                                                                                                                 |

**Phone:** a citation opens below its statement. **Keyboard:** each number `[1]` is a button that moves the focus to the citation; Escape goes back.

### P18 Open questions, `/questions` (FR-67)

**Content:** tabs Open and Closed; an item has a title (max 200 characters), year, where it comes from (own, run, deleted run), links to documents and sources, date, history of facts. Actions: "Add a question", "Add a fact", "Close" with a last note, "Open again", "Ask the analyst" (copies the title to P16; the history is not sent). Old facts cannot be changed or deleted; the page says so. **Calls:** `GET`, `POST /api/open-questions`, `PATCH .../{questionId}`.

States: empty "No open question." / conflict: the new fact is added after the other one, after a notice / common. **Phone:** one list, an item opens as a page part.

---

## 11. Sources and activity

### P19 Official sources, `/sources` (FR-50, FR-52, needs only L)

**Content:** table: title, publisher, federation or canton, tax year, valid from and to, date of download. Filters: publisher, year, canton (public data, but also not in the URL). Text: "A person approved each source. The analyst can use only these." **Call:** `GET /api/corpus/sources`. Empty: "No source is approved yet. The analyst will answer 'I do not know'."

### P20 Source, `/sources/:versionId` (FR-51, FR-55, FR-61)

**Content:** all fields of FR-51 (publisher, URL as a normal external link, canton, tax year, valid from and to, download date, hash), state, text of one page with page numbers, the marked quote if the user came from a citation, "Download the official file". The mark comes from the memory store; after a reload the page opens without the mark.

States: `REPLACED`: "There is a newer version." with a link / `WITHDRAWN`: "This source was withdrawn on 1970-01-01." / common. External links have `target="_blank"`, `rel="noopener noreferrer"` and the words "opens the site of (publisher) in a new tab". In the same tab the opened vault would be gone.

### P21 Activity, `/activity` (FR-32, FR-90, needs only L)

**Tab Access log:** newest first: time, action as text, device or session, record ("a document", without its name). If the vault is open, the page can add a link "Open" to the record. Actions of README section 18 have the text key `log.<action in lower case>`. `VAULT_CODE_REPLACED` is "Vault code replaced" ("Tresorcode ersetzt"). `SECURITY_ALARM` stands out with an icon and the text "Contact the operator". Hint: "Entries are kept for 12 months." **Call:** `GET /api/access-log`.

**Tab Work:** own jobs: type as text, state, start, duration, reason of a failure. Actions: "Stop", "Try again" (needs an open vault), "Stop all work" (`POST /api/jobs/cancel-all`, asks once). Locked: jobs are shown without document names. **Calls:** `GET /api/jobs`, `POST .../cancel`, `.../retry`.

States: empty "Nothing yet" per tab / waiting "0 tasks wait for unlock" with "Unlock" / common. **Phone:** lists with two lines per entry.

---

## 12. Settings

`/settings` has a second navigation: General, Keys, Sessions, AI, Export, Account. On a phone it is a list of links, and each part is its own page with the button "All settings" ("Alle Einstellungen"). Each setting is saved by itself with a visible result. There is no "Save all".

### P22 General, `/settings` (FR-13, needs L)

| Block               | Content                                                                                                                                                                                  | Call                                 |
| ------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------ |
| Profile             | Name and email of the login, read only: "You change this in your login account."                                                                                                         | `GET /api/me`                        |
| Language            | English, Deutsch. Works at once. "Answers of the analyst use this language."                                                                                                             | `PATCH /api/account`                 |
| Theme               | System, light, dark. Saved in this browser only                                                                                                                                          | -                                    |
| Household (needs V) | Vault name; persons with name, role ("Person 1", "Partner", "Child", "Other person" for `PRIMARY`, `PARTNER`, `CHILD`, `OTHER`) and birth year if the pack needs it; add, change, remove | `GET /api/vault`, `PATCH /api/vault` |

If the vault has `contentDamaged`, the household block shows empty fields and above them: "The name and the persons of your vault cannot be read. Enter them again. When you save, the old ones are lost for ever." (de: "Der Name und die Personen Ihres Tresors sind nicht lesbar. Geben Sie sie neu ein. Wenn Sie speichern, sind die alten für immer verloren.") Documents and returns stay, but they can name an old person. Then the person must be chosen again.

If the vault is locked, the household block shows "Unlock to see this." with a button. If `/api/me` has no name or email, the block shows only the link to the login account.

### P23 Keys, `/settings/keys` (FR-03 to FR-05, FR-14, FR-17, FR-18, needs S)

**Content**

1. The FR-05 sentence.
2. List of the two methods: icon and kind, label, made on, last use, state. For the recovery key: key number and date. Above it, how many keys open the vault now; only a tested key counts. A press on a method shows its details beside the list, on a phone in place of it. The vault code or the key itself is never shown: "The app cannot show this code." / "The app cannot show this key."
   - **Name:** the button "Change the name" ("Namen ändern"), or "Give it a name" ("Namen geben") when there is none, opens a form with one field, 1 to 200 characters. Help: "For example where you keep it. Never write the code or the key itself here." ("Zum Beispiel, wo Sie ihn aufbewahren. Schreiben Sie hier nie den Code oder den Schlüssel selbst.") `PATCH /api/vault/methods/{methodId}`. After it: "The name is saved." ("Der Name ist gespeichert.") There is no version, so the last change wins. When somebody else has changed the name, the details show the new name and the field keeps the typed one. After an error the typed name stays too. At a lock, the names and the typed name go away at once. When a new list no longer has the key whose form is open, the form stays with its typed name until the person closes it.
3. "Replace the vault code", "New recovery key". Nothing can be added or removed alone. One replacement runs at a time, because a key change also deletes an unfinished method of the other kind (01, section 15).
4. "Lost or stolen" (from the gate step), in this order: lock everywhere; replace the lost code or key; "Encrypt all data again" (`D-FRESH-CHECK` with `LOST_METHOD`, `POST /api/vault/key-change`), which gives all data new keys. Text: "A person who has the lost key **and** an old copy of our database can still read what was stored then."
5. During a key change: progress "0 of 0 done. You can go on working. It continues at the next unlock."

**Replace the vault code:** `D-FRESH-CHECK` (`REPLACE_VAULT_CODE`), then a side panel with three steps.

| Step    | Content                                                                                                                                                                                                                                                                                                                                                                                                                   |
| ------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1 Save  | First: "Save the new code as a new entry. Keep the old entry until the new code is checked. A password app can overwrite it, and until the check only the old code opens your vault." Then "Show my new vault code", and the code and the form as in P02 step 2, also with both "Copy" buttons, the heading "For your password app" and the sentence for a password app that does not ask. The field has no "Show" button |
| 2 Check | An empty field, as in P02 step 3. "After this check the app makes a new vault key and ends all other sessions. A person who has the old code **and** an old copy of our database can still read what was stored then."                                                                                                                                                                                                    |
| 3 Done  | "The new code opens your vault. The old code no longer works. Delete it where you kept it."                                                                                                                                                                                                                                                                                                                               |

Until the test passes, the old code stays valid. If the user stops before, the new code is thrown away, and the next try starts with a new one.

**New recovery key:** `D-FRESH-CHECK` (`REPLACE_RECOVERY_KEY`), sheet, typing test. Only then the page says which paper to keep and which one to destroy, with the texts of step 6 of the set-up (P02). A paper without a number is never one to destroy. Until the test passes, the old key stays valid.

| State                                                                         | Display                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| ----------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Locked                                                                        | Kinds and states are shown, labels and the key number are not: "Unlock to see names and change keys."                                                                                                                                                                                                                                                                                                                                                                                                                         |
| Loading, error                                                                | The heading and the topics stay. Error: "The keys cannot be shown." ("Die Schlüssel können nicht angezeigt werden.") with "Try again". When a later read fails, the list stays, and a notice bar says: "The keys could not be read again. This list can be old." ("Die Schlüssel konnten nicht neu gelesen werden. Diese Liste kann veraltet sein.") with "Try again". After a good answer the focus goes to the heading, and after a second failure a screen reader says it again. A saved name also reads an old list again |
| The content of a key has a form that this build does not know (01, section 5) | `internal_error`, so the display is the one of an error. No key is shown as damaged, and none can get a name                                                                                                                                                                                                                                                                                                                                                                                                                  |
| `UNTESTED`, `ENROLLED`                                                        | "Not finished" ("Nicht fertig"). Such a key does not open the vault and does not count                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| Only one key                                                                  | The same page: "1 key opens your vault now" ("1 Schlüssel öffnet jetzt Ihren Tresor")                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| No tested key                                                                 | The same page: "No key opens your vault now" ("Kein Schlüssel öffnet jetzt Ihren Tresor")                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| `contentDamaged`                                                              | In the row of this method: "The name cannot be read. Give it a new name." ("Der Name kann nicht gelesen werden. Geben Sie einen neuen Namen.") with the button "Give it a name". For the recovery key, no key number is shown: a missing number does not mean 1 here                                                                                                                                                                                                                                                          |
| `oldKeyMissing`                                                               | In the row of this method: "The name cannot be read now. Nothing was deleted. Contact the operator." ("Der Name kann im Moment nicht gelesen werden. Es wurde nichts gelöscht. Wenden Sie sich an den Betreiber.") There is no button for a new name. For the recovery key, no key number is shown                                                                                                                                                                                                                            |
| Replacement not finished                                                      | Notice bar: "Your new vault code is not finished. Only the old code opens your vault." Button "Start again". For the recovery key: "Your new recovery key is not finished. Of your recovery keys, only the old one opens your vault." ("Ihr neuer Wiederherstellungsschlüssel ist nicht fertig. Von Ihren Wiederherstellungsschlüsseln öffnet nur der alte Ihren Tresor.") There is no notice bar when no tested key of the same kind exists                                                                                  |
| `key_change_running`                                                          | All change buttons are off with the reason. If it comes at the test in step 2: "New keys are being set. Try again in a few minutes." The new code stays, and the field stays open                                                                                                                                                                                                                                                                                                                                             |
| Test failed, mistake in the code, wrong kind                                  | As in P02                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |

### P24 Sessions, `/settings/sessions` (FR-15, needs L)

**Content:** list of open vault sessions: device type, start, end time, mark "This browser". Actions: "End" per session, "Lock everywhere". Text: "End a session that you do not know, and then replace the lost key." with a link to P23. **Calls:** `GET /api/vault/sessions`, `DELETE .../{sessionId}`, `POST /api/vault/lock`. Empty: "No vault is open." An end that gets `not_found` counts as "already ended": the page loads the list again and shows no error. In `CLOSING`: only the notice (2.3).

### P25 AI, `/settings/ai` (FR-71, FR-92, NFR-31, NFR-32, needs L)

1. **Provider:** name, model, country, how long the provider keeps the text, link to its terms. More than one provider: choice, each with these facts.
2. **Consents:** one row per provider and purpose ("Read uploads", "Analyst"): state, text version, given on, taken back on. "Give consent" (needs an open vault, `D-AI-CONSENT`), "Take back" (works also with a locked vault). Before taking back: "Work that waits is cancelled, work that runs is stopped. Text that was already sent cannot be called back." Only one consent per purpose is active: a new provider replaces the old one, and the page says so.
3. **Cost of this month:** used, reserved, limit, as numbers and as a bar (`Meter`) with a text, and "Calculated with our price list." Limit: `MoneyField`, `PATCH /api/account`. The highest permitted limit is fixed by the operator.

| State                | Display                                                                       |
| -------------------- | ----------------------------------------------------------------------------- |
| Consent `OUTDATED`   | "The provider changed (country, storage time or text). Agree again to go on." |
| Numbers not readable | "The cost cannot be read. No AI call starts until then."                      |
| No provider          | "No AI provider is set up." The rest is hidden                                |

### P26 Export, `/settings/export` (FR-09, needs V)

1. What is inside (list of FR-09) and the warning: "The files are **not** encrypted. Keep them in a safe place."
2. Button "Prepare the export": `D-FRESH-CHECK` (`EXPORT`), `POST /api/exports`.
3. List of parts: number, size, state "not loaded", "started", and a download link each. "The app cannot see if your browser saved the file."

| State                                              | Display                                                                                                                                                                          |
| -------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Empty vault                                        | "There is nothing to export."                                                                                                                                                    |
| Planning                                           | "Making the list of parts..."                                                                                                                                                    |
| Locked between two parts                           | "Part 1 can finish. Unlock again for the next part." The list is valid for 4 hours (T, see 05); after this (`not_found`) or after "Lock everywhere": "Prepare the export again." |
| A second part while one runs (`too_many_requests`) | "Wait until the first part is ready."                                                                                                                                            |
| Phone                                              | Hint: "Use a computer for a large export." The size is shown before                                                                                                              |

### P27 Account, `/settings/account` (FR-16, needs L)

**Content:** "Delete my account" with what is deleted, what stays (access log for 12 months without your name; backups for max 35 days; text at the AI provider by its own rules), "Export first" (link to P26).

```mermaid
flowchart TD
  A[Delete my account] --> B{Can you use the vault code or the recovery key?}
  B -- yes --> U[Unlock, if the vault is locked] --> E[Offer the export] --> G[Type DELETE] --> F["D-FRESH-CHECK: DELETE_ACCOUNT"] --> H["Deleted at once, back to /welcome"]
  B -- no --> L[New login at Keycloak] --> M[Waiting time: 7 days] --> N[CLOSING: date, Cancel button]
```

The word to type is translated ("LÖSCHEN"). **Calls:** `POST /api/account/deletion`, `DELETE /api/account/deletion`.

| State                  | Display                                                                                                                                                                                                        |
| ---------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `CLOSING`, waiting     | "Your account is deleted on 1970-01-01." Button "Cancel the deletion". It asks for no vault code, because the vault is locked. All other pages except those of 2.3 lead here                                   |
| `CLOSING`, running     | "The deletion runs. It cannot be stopped."                                                                                                                                                                     |
| `fresh_login_required` | "Log in again to confirm that it is you." The button loads `GET /api/auth/login?prompt=login&ui_locales=…` with the language of the page (01, section 12.2). The return path brings the user back to this page |
| Without a vault        | Only the way with the new login                                                                                                                                                                                |

---

## 13. Administration and public pages

The admin area is in the same app and shows "Administration" in the heading. It gives no access to a vault.

### P28 Corpus editor: sources, `/admin/corpus` (FR-53, FR-55, needs CE)

**Content:** table: title, publisher, canton or federation, newest approved version, number of drafts, "needed by the pack, missing" (from `coverage`, 06, section 16.8). Button "Add a source" (side panel: publisher, title, URL, jurisdiction). **Calls:** `GET`, `POST /api/admin/corpus/sources`. Empty: "No source yet."

### P29 Corpus editor: one source, `/admin/corpus/:sourceId` (FR-51 to FR-55, needs CE)

1. Versions with state, tax year, valid from and to, hash, who approved it and when. Coverage: which needs of the pack are covered per year.
2. "Add a version": file and all fields of [06](06-ai-analyst.md), section 16.2. The hash is calculated by the server and shown.
3. "Compare": old and new text side by side, changed lines with `+` and `-` signs and words, "Next change", and the fields that differ. "Download the file" opens the PDF outside the app, because the app has no PDF viewer.
4. "Approve": lists all signed fields and the version that will be replaced. Four checkboxes with the points of 06, section 16.3. The button is off until all are set. "Withdraw": "Earlier answers that cite it show a warning."

States: `DRAFT` without a file: "File is missing" / no earlier version: "First version, nothing to compare" / file is processed / `state_conflict`: "Another editor changed this version." / common. **Phone:** reading and withdrawing work; the comparison shows one text below the other.

### P30 Operator, `/admin/operations` (FR-91, needs OP)

**Content:** 1. Runners: last sign, version, age of the virus signatures, units. 2. Backup age, number of open vaults. 3. Jobs by type and state, failure codes of the last days. 4. Job list: ID, type, state, code, times, tries. 5. Table per user ID: storage and cost of the month. No name, no email, no document. An old number has the word "old" (runner without a sign, signatures over 7 days, backup over 24 hours).

**Calls:** `GET /api/admin/ops/jobs`, `/users`, `/system`. Read again every 30 s (T) while visible. Text at the top: "This page shows technical data only." **Phone:** blocks one below the other; tables scroll sideways inside their frame.

### P31 Privacy, `/privacy` (NFR-31, NFR-32, needs A)

**Content:** what the app stores and where (countries); the true sentences of architecture.md 4.2, word by word, also "They can see technical data ..."; what the running server and an AI provider can read; how long data is kept; your rights and the contact of the operator; what the log holds. A lawyer checks the text before the first invited household. It is a static text in both languages with a version and a date. It works without login and in every app state.

**True today and planned:** a sentence about a function that does not work yet has the mark "Planned". The change that finishes the function, or that stores a new kind of data, also changes the row in `app/privacy/content.ts`, the version and the date of the text (part 10, section 20). A row is split when only a part of it works. A danger of today never has the mark. Each record of architecture.md 4.9 has a row, or `content.test.ts` has the reason why not. A time that depends on a job of the operator says so, and that the job must end well and not only run. Until a lawyer has read it, a bar above the text says that it is a draft. Without a value from the operator, the countries and the contact are not invented: the page says that they are missing.

### P32 Not found, `*`

"This page does not exist." Buttons "Home" and "Documents". Same page for a wrong ID in a path and for a missing role. The unknown path is not sent to the server and not shown on the page.

---

## 14. Dialogs and error screens

All dialogs: name from the heading, focus goes in and back to the button that opened it, Escape means "no change", a click outside does nothing, the background is `inert`. The first focus is on the heading or the first field, never on the dangerous button. Each new step in one dialog sets the first focus again.

### 14.1 `D-LOCK-WARNING` (FR-06)

Opens 2 minutes (L03) before the nearer end time, in each visible tab.

|                           | Idle time ends                                               | Total time ends                                                                                                |
| ------------------------- | ------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------- |
| Heading                   | Your vault locks soon                                        | Your session ends soon                                                                                         |
| Text                      | "It locks at 00:00, in 2 minutes, because nothing was done." | "It ends at 00:00, in 2 minutes, because the time of this session is over. A new unlock starts a new session." |
| If there is unsaved input | "Unsaved input on this page will be lost."                   | same                                                                                                           |
| Primary                   | Stay open (`POST /api/vault/activity`)                       | Unlock again now (check `UNLOCK`)                                                                              |
| Second                    | Lock now                                                     | Lock now                                                                                                       |

- "Unlock again now" makes a new vault session while the page stays. The server then ends the old one (01, section 10.5). So the user keeps the page and the input. The other tabs get `opened` and stay open too. If it is refused, the old time goes on. If the page locks while the unlock is on its way ("Lock now" or the end time), it stops the call. The service can still finish it. Then a session is left whose cookie no browser has: nobody can use it, and it ends at its idle end.
- The form for the vault code is the next step of the same dialog, with the heading "Unlock again". The code goes away with the form: at the lock, at Escape and after an error. While the unlock runs, this tab does not poll, sends no activity call, sends no file and does not ask `/api/me` before the end, also when Escape has closed the dialog: a call with the old cookie would say that the vault is locked, and the page would lose its input. A file that is on its way stops at the press of "Unlock" and goes again from its start after the answer, because the service refuses it at the end of its session (01, section 10.5). If the form cannot be loaded, the dialog says it, and the page stays.
- At the total end there is no "Stay open", because it cannot help. An idle end that is up to 15 s before the total end counts as the total end, in the whole page and also for the reason on P03: the service skips such a small gain (01, section 10.3), so only a new unlock can give more time. The time in the text is the nearer one. The text names no number of minutes: L02 is a value of the operator, and a session can be shorter (next point).
- A session also ends with the login (01, section 10.3: `docvault.session.login-max`). Then a new unlock gets the same total end. The page knows the end of the login from `loginEndsAt` of `/api/me`, in each tab and also after a new load. If it is not more than 15 s after the total end, the login ends the session. For the total end of such a session the dialog has the heading "Your login ends soon", the text "Your vault locks at 00:00, in 2 minutes, because your login ends then. A new unlock gives no more time. After that, log in again." and only "Lock now", and the lock state button offers no "Unlock again now". The sentence about unsaved input is the same as for the other two ends: a new login loads the page again, so the input is lost. If the login ends later than that, "Unlock again now" gives more time and is offered; the new session then ends with the login, and its warning says so. After a fresh login (01, section 12.2) the page asks for the new end before the warning (section 3.7). **Limit:** after a fresh login in another tab in the last 2 minutes, a warning that is open already still says "A new unlock gives no more time", until the page asks again 5 seconds before the end. It says too little and never too much: the vault locks at the time that it names, and a new load of the page shows the new end at once.
- After the answer to "Unlock again now" the form step is over, with the ends that the service tells then. The dialog never waits for a later end. If the old end passes before this answer, the dialog closes and the page stays, for 5 seconds at the longest (section 4).
- "Stay open" that the page itself stops, because a logout or a call for a new session starts, is no fault and says nothing. "Stay open" that fails, or gets no answer in 10 seconds (T): the dialog stays and says: "This page still locks at the old end time, but the vault can stay open until 00:00. Try again." The service can have moved the end before the answer was lost, also before an answer with an error. The time is the same as after a "Lock now" that failed (section 4). The next answer of the service corrects the end time of the page.
- Escape closes the dialog and changes no time. The lock state button in the shell then shows the minutes. If the end time is still the same at 1 minute, the dialog opens once more.
- The minutes are those of the service (section 3.7), and the page compares them each second (T), so they are right within 1 second after a sleep. After the end time there is no warning: then nobody knows that the vault is open, and the page locks (section 4).
- The time is written as a clock time and as minutes. It is announced at opening and at 1 minute, and at no other time. Role `alertdialog`.
- It opens above another dialog and above a `SidePanel` too (section 6.4). Files that are on their way go on. They are no unsaved input: after a lock they go on with the next unlock. In the code only this dialog has the property `aboveDialogs` of `AlertDialog`.
- Another tab that extends the time closes the dialog.

### 14.2 `D-FRESH-CHECK` (FR-18)

Shows the action in words ("You want to export all your documents."), the form for the vault code (section 5) with "Confirm", and "Use the recovery key". Flow for both kinds: `POST /api/vault/checks` with the purpose and the kind, then `PUT .../unlock-key`. The user enters the code for each check; the browser never keeps it for a later one. The check ID goes only to the call that asked for it, in `X-Docvault-Check`, and is used once. It is valid for 2 minutes; if the action comes later, the dialog opens again. If the user enters the other kind in the field, the check goes on with it. States: in work, mistake in the code, refused, time over, too many tries (texts as in P03, and "Nothing was done."). After too many tries, and if the list of the keys is damaged, the dialog has only "Close". The second opening has the heading "Confirm again with your key" and says that the time is over. After a second old check the page shows the error. In the set-up no recovery key is tested yet, so there the dialog takes only the vault code and has no "Use the recovery key". Codes that another key cannot change (`vault_locked`, `state_conflict`, `key_change_running` and those of the login) close the dialog, and the page decides.

### 14.3 `D-AI-CONSENT` (FR-64, FR-71)

Texts: [06](06-ai-analyst.md), section 4.4. Order on the page: title; what is sent; `ProviderFacts` (provider, model, country of processing and of storage, how long the text is kept); that tax papers can show sensitive data; that the provider can read the text while it works; how to take it back; that the app also works without AI; text version. Two buttons of the same size: "Agree" and "No, thank you". Nothing is chosen before. "Agree" goes on to the content of `D-FRESH-CHECK` (`GIVE_CONSENT`) in the same dialog. After "No, thank you" the app goes on without AI and does not ask again in this session. One dialog, one purpose.

### 14.4 `D-RUN-APPROVAL` (FR-64, FR-66)

Full-height dialog, on a phone a full page.

1. "These documents are sent to (provider) in (country)." with the number "0 of max 50".
2. List: checkbox, name, type, year, pages, reason (found by your question, named in a finding, has unclear values, same year, chosen by you). The first proposals are already chosen. "Add documents": search field with the query of P05. "Show" opens a small view of the first page.
3. For a year analysis also: "Values of **all** documents of both years are sent", with the full list, closed at first, and the list of findings that the app made.
4. Also sent: the question or note, the year and the canton. Persons go as a role, for example "person 1". Never sent: file names, your name, your email.
   Notes, if they apply: "There is no approved official source for this year yet. The app can find amounts, but it cannot answer questions about rules." "There is no earlier year." "Some values are not checked."
5. Max cost of this run and what is left this month.
6. "Send and start", "Cancel".

States: no document found: "No document fits your question. Add documents by hand." / more than 50: the button is off, "Remove 0 documents" / `ai_limit_reached` / consent missing: the button says "Go on to consent".

### 14.5 `D-CONFLICT`

"This was changed in another window or on another device." Two columns: "There now" and "Yours", only the fields that differ. Buttons "Keep what is there", "Use mine" (sends again with the new version). If a comparison is not possible (page ranges, long lists): only "Load again", and own text can be marked and copied.

### 14.6 `D-DELETE` (FR-10)

Names the thing and the result: "Delete TEST-letter.pdf? The file, its text and its values are deleted. Backups keep locked copies for max 35 days." The button says "Delete document", not "OK".

| Case                                                                                                 | Extra                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| ---------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Changed since the dialog opened (`version_conflict`)                                                 | Nothing is deleted. The dialog loads the record again and says what goes now                                                                                                                                                                                                                                                                                                                                                                                                                        |
| Already gone (`not_found`), for example after a call that was sent again because its answer got lost | This is no fault: "Already deleted." ("Bereits gelöscht.")                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| Used in a frozen return (`used_in_frozen_return`)                                                    | Second question: "A frozen return uses this document. The frozen copy stays, but the original is gone." Then the same call with `&confirm=frozen`                                                                                                                                                                                                                                                                                                                                                   |
| One document of a split scan                                                                         | "The original scan stays until its last document is deleted."                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| Text was sent to an AI provider                                                                      | "The provider can keep the text for (time)."                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| Year                                                                                                 | Number of documents, type the year to confirm. If the return has frozen copies: "0 frozen copies of this year are deleted too", with their filing dates, and the call with `?confirm=frozen`                                                                                                                                                                                                                                                                                                        |
| Year with `contentDamaged`                                                                           | "This year cannot be opened. Only the entry of the year and its return are deleted. All documents stay." No year to type, because nobody knows it. The frozen copies as above                                                                                                                                                                                                                                                                                                                       |
| Year with `oldKeyMissing`                                                                            | "This year cannot be read now. The operator can perhaps still save it. If you delete it, nobody can save it any more. Only the entry of the year and its return are deleted. All documents stay." ("Dieses Jahr kann im Moment nicht gelesen werden. Der Betreiber kann es vielleicht noch retten. Wenn Sie es löschen, kann es niemand mehr retten. Es werden nur der Eintrag des Jahres und seine Steuererklärung gelöscht. Alle Dokumente bleiben.") No year to type. The frozen copies as above |
| Year that is in the list twice                                                                       | "This year is in the list twice. Only this entry and its return are deleted. All documents stay." Type the year to confirm. The frozen copies as above                                                                                                                                                                                                                                                                                                                                              |

**One document or one upload on P05 (artyomsv/scrivener#279).** The dialog says only what the service said, and the call sends exactly what the dialog says (03, section 6). The page works out nothing: `last` is the opposite of `sharesUpload` of the document, and `documents` is the number of `documentIds` of the upload.

| What goes                                                                                         | The dialog says                                                                                                                                                                                                                                                                     | The call      |
| ------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------- |
| A document that has its file alone (`sharesUpload` is false). "The file" is the uploaded original | "The file, its text and its values are deleted. Backups keep locked copies for max 35 days." (de: "Die Datei, ihr Text und ihre Werte werden gelöscht. Backups behalten gesperrte Kopien höchstens 35 Tage.")                                                                       | `last=true`   |
| One document of a scan with others (`sharesUpload` is true)                                       | "The document, its text and its values are deleted. Backups keep locked copies for max 35 days." and "The original scan stays until its last document is deleted." (de: "Der Original-Scan bleibt, bis sein letztes Dokument gelöscht ist.")                                        | `last=false`  |
| An upload without a document                                                                      | "The file is deleted. It never became a document. Backups keep locked copies for max 35 days." (de: "Die Datei wird gelöscht. Sie ist nie ein Dokument geworden. …") The button says "Delete file"                                                                                  | `documents=0` |
| An upload with documents                                                                          | "The file and its 2 documents are deleted, with their texts and their values. Backups keep locked copies for max 35 days." For one: "The file and its document are deleted, with its text and its values." The button says "Delete file and 2 documents"                            | `documents=2` |
| A record with `oldKeyMissing`                                                                     | Before the text: "This cannot be read now. The operator can perhaps still save it. If you delete it, nobody can save it any more." (de: "Das kann im Moment nicht gelesen werden. Der Betreiber kann es vielleicht noch retten. Wenn Sie es löschen, kann es niemand mehr retten.") | as above      |
| A record that does not open                                                                       | The heading is "Delete this document?" or "Delete this file?". For a damaged one, first: "This cannot be read, so nobody knows its name." (de: "Das ist nicht lesbar, deshalb kennt niemand seinen Namen.")                                                                         | as above      |

- **After `version_conflict`** the dialog reads again: a document from the list (as the rename form of P05, so the access log gets no line), an upload from the list of uploads and, if it is not there, alone. It says "This was changed in another window or on another device. Nothing was deleted." with "Read what is deleted now, and decide again.", shows the new state with the first focus on the heading again, and sends only after a new press. If the scan stayed before and goes now, it adds: "This is the last document of the scan. The original scan is deleted too." If the read does not find the document, the dialog says so with the text of the code and has no button that deletes. It never says "Already deleted" then, because the list can miss a document that moves (P05).
- **After `not_found`** of the deletion, or of the read of an upload: the dialog closes with "Already deleted.", and the page goes on as after a deletion.
- **After a deletion** the row leaves the list at once, the list and the uploads in work are read again, and a toast says "TEST-letter is deleted." (de: "TEST-letter ist gelöscht."), without a name "The document is deleted." or "The file is deleted.". The focus goes to the heading above the list, which says how many documents are left; without a list to the heading of the page; in the upload panel to the list of the files.
- **The dialog closes 700 ms after the press at the earliest**, also when the answer comes sooner. So the second press of a double click ends in the dialog. On the page behind it, this press would take the focus from the heading or press a button there. The row is gone before that, in the list, in the uploads in work and in the upload panel, and the button that deletes stays busy. A lock or another login in this time closes the dialog without a toast. "Back" of the browser closes it too, and the toast still comes on the next page.
- **Another fault** stays in the dialog with the text of its code and "You can try again. If it is deleted already, the app says so.". If the dialog could not read what would go, it says "The app could not read what would be deleted, so it deletes nothing." and has only "Cancel".
- **The button that deletes waits.** It takes a press only when the question stands there for 700 ms, and a press that began before counts as none. So the second tap of a double tap on "Delete" deletes nothing, and neither does a press that was on its way to another button. It is off until then, with the text of the question as its reason. The wait starts again with each new text: the answer of the first read, the new question after `version_conflict`, and a fault. It starts again too when the lock warning above the question closes: "Stay open" can stand at the same place.
- **The buttons keep their places.** While the dialog of the upload panel reads what would go, it shows "The app reads what would be deleted." (de: "Die App liest, was gelöscht würde."), and the button that deletes stands there already, off. The place has the width of its longest usual words. So it never comes to the place where "Cancel" was.
- One press sends one call. Before the press, "Cancel" and Escape close the dialog and send nothing. A click outside does nothing. **While the deletion is on its way** (max 10 seconds) they do not close it, because it would look cancelled: the dialog says "The deletion was sent, and the answer is not here yet. Please wait." (de: "Die Löschung wurde gesendet, und die Antwort ist noch nicht da. Bitte warten Sie."), and a fault is told in it. After a refusal nothing is on its way, and "Cancel" works again while the dialog reads. A lock, a logout and another login close the dialog at any time and take its name away (section 4).
- **Not built yet:** the second question for a frozen return, because no return can be frozen (E29): `used_in_frozen_return` shows its text, and `confirm=frozen` is never sent. The line about the AI provider, because the service does not say what was sent (E20). The deletion of several documents, because the list has no selection. The deletion of a year (P09).

### 14.7 Error screens

They have no own path. They replace the page and never show content.

| ID  | When                                                                                       | Text and actions                                                                                                                                                                                                                                                                               |
| --- | ------------------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| X1  | No connection at start                                                                     | "The app cannot reach the server." Try again. Tries again by itself with a growing pause                                                                                                                                                                                                       |
| X2  | `service_unavailable` at the start of the app. Later it is an error of the part that asked | "The service is not ready. Your data is not lost." Count down of `Retry-After`, Try again                                                                                                                                                                                                      |
| X3  | `login_service_unavailable`                                                                | "The login service does not answer." Try again                                                                                                                                                                                                                                                 |
| X4  | Error in the program                                                                       | "Something went wrong in this page." Load again, Lock now, Details (page ID, request ID, version)                                                                                                                                                                                              |
| X5  | New version, old files are gone                                                            | "A new version is available." Load again. When the missing file is the one of the shell, or it did not come in 30 s (section 2.4), also Lock now                                                                                                                                               |
| X6  | Browser without the needed functions (WebCrypto, `BroadcastChannel`)                       | List of what is missing in plain words, link to P31                                                                                                                                                                                                                                            |
| X7  | The first files of the app do not come, or its program fails before the first page         | In both languages: "The app does not load. Check your connection and load the page again. Your documents are not affected." (de: "Die App lädt nicht. Prüfen Sie Ihre Verbindung und laden Sie die Seite neu. Ihre Dokumente sind nicht betroffen.") One button "Load again" (de: "Neu laden") |

X7 stands in `index.html` and not in the text files, because they can be what is missing. The app shows it at once when its first text file fails. CSS alone shows it 10 seconds (T) after the start, so it also comes when a file hangs, when the first script is missing or when the program fails before the first page. After such a fault of the program, "Check your connection" does not name the cause, because X7 has one text for all cases. "Load again" is right in both cases. The button is a link to the same page, so it needs no script. If the file comes late, the app takes the place of X7. The name of the tab is "Start" (the same word in both languages) until the app or the text of X7 gives its own one. Without the first script, or when the program fails before it asks for its texts, it stays. X7 has no header, because nothing knows the name of the app then. Two files are needed before anything can be on the page: while `theme.js` or the CSS file hangs, the page stays empty. When the CSS file answers with an error, X7 can show at once and without its look, because only the CSS hides it.

`web` answers errors of its own with the same format or without a JSON body. Then the status gives the code: 413 `file_too_large`, 429 `too_many_requests`, 502, 503 and 504 `service_unavailable` (X2), all others `internal_error`.

The pause of X1 is 5, 10, 20, 40 and then 60 seconds (T). X2 waits for the longer one of this pause and `Retry-After`. When the service is back, X1 and X2 go away with the next try, without a new load of the page. So this normally needs one pause: after a short fault some seconds, after a long one up to 60 seconds. It can need one more, because a try in the first 3 seconds after the return can still get 502 (09, section 9). A longer `Retry-After` makes the pause longer. Who does not want to wait uses "Try again". An error of the program that comes before the first page shows X7 after its 10 seconds, because the app never takes its place. Unknown `/api` paths must never answer with `index.html` (see 09).

---

## 15. Components

Behaviour from React Aria Components, look from CSS Modules with tokens. No component has a colour value. Sizes come from `--text-*` and `--space-*`.

### 15.1 Primitives (`design/primitives`)

| Component                                                    | Variants and states                                      | Notes                                                                                                                                                                                                                                       |
| ------------------------------------------------------------ | -------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Button`                                                     | primary, secondary, quiet, danger; busy; off with reason | "Off with reason" stays focusable (`aria-disabled`) and shows the reason as text                                                                                                                                                            |
| `IconButton`                                                 |                                                          | Name is required by type                                                                                                                                                                                                                    |
| `Link`, `ExternalLink`                                       |                                                          |                                                                                                                                                                                                                                             |
| `TextField`, `TextArea`, `SearchField`                       | error, hint, counter; only to read, off                  | Label always visible, never only a placeholder. A text over the limit stays in the field, and the counter shows it                                                                                                                          |
| `GroupField`                                                 | error, off                                               | One of the 9 fields for a recovery key. Uncontrolled like `SecretField`                                                                                                                                                                     |
| `SecretField`                                                | shown, hidden; error, hint, off, only to read            | For the vault code. Uncontrolled: its owner reads and empties it. Has the button "Show", but not for a new code                                                                                                                             |
| `MoneyField`                                                 | CHF and other currencies                                 | Own component on a text field. Decimal text, never a JavaScript number                                                                                                                                                                      |
| `DateField`, `YearField`                                     |                                                          | Typed input first, calendar second                                                                                                                                                                                                          |
| `Select`, `ComboBox`, `MultiSelect`                          | error, hint, off                                         | `ComboBox`: free text with suggestions. `MultiSelect`: a filter, its button shows the label and the number of chosen values. `Select` and `MultiSelect` are buttons, which have no `aria-invalid`: the error is in their description        |
| `SegmentedButtons`                                           |                                                          | Two to four short choices in one row, buttons with `aria-pressed`. Works at once                                                                                                                                                            |
| `Checkbox`, `RadioGroup`, `Switch`                           | error, hint, off                                         | `Checkbox`: "yes" is orange, "pick" only selects something and is ink. A `Switch` works at once and has no error                                                                                                                            |
| `FileDrop`                                                   | idle, over, off                                          | Always with a button                                                                                                                                                                                                                        |
| `Dialog`, `AlertDialog`, `SidePanel`                         | `AlertDialog`: `aboveDialogs`, only for `D-LOCK-WARNING` | Name is required by type                                                                                                                                                                                                                    |
| `Menu`, `Tabs`, `LinkTabs`, `Disclosure`, `Tooltip`          |                                                          | A tooltip never holds needed information. `IconButton` shows its name in one                                                                                                                                                                |
| `Table`, `CardList`, `Pager`                                 | sort, selection, empty, loading                          | The table becomes a `CardList` where it has less than 52 rem, so always on a phone. A table with few columns can have a lower limit. `Pager` says "1 of 1". `Table` loads with a `Skeleton`, and its sort is a result for the polite region |
| `Stepper`                                                    | done, now, open                                          |                                                                                                                                                                                                                                             |
| `Toast`, `NoticeBar`, `ErrorPanel`, `EmptyState`, `Skeleton` | `NoticeBar`: info, success, warning, danger              | `NoticeBar` with danger and `ErrorPanel` speak through the assertive region. `Skeleton` with a title says what runs                                                                                                                         |
| `Meter`, `Progress`                                          |                                                          | Always with a text value                                                                                                                                                                                                                    |
| `SplitPane`                                                  |                                                          | `role="separator"`, arrows change the size                                                                                                                                                                                                  |
| `Icon`                                                       | one set, fixed names                                     | Own SVG files in `design/icons`; the file name is the name. `scripts/icons.ts` makes the shapes for the code, and a test compares both                                                                                                      |

### 15.2 Domain components (`design/domain`)

| Component                           | Shows                                                                                                            | Used on                               |
| ----------------------------------- | ---------------------------------------------------------------------------------------------------------------- | ------------------------------------- |
| `LockState`                         | Open or locked, minutes left                                                                                     | Shell                                 |
| `ValueState`                        | One of 4 states: icon, word, token `--color-machine`, `--color-calculated`, `--color-checked`, `--color-unclear` | P06, P10, P12, P17                    |
| `MoneyText`, `DateText`, `YearText` | Swiss format, `—` if missing                                                                                     | All                                   |
| `JobState`, `UploadState`           | Section 6.5                                                                                                      | P04, P05, P06, P17, P21               |
| `DocumentTitle`                     | Type icon, name, year                                                                                            | All                                   |
| `PageViewer`                        | Image, SVG marks, text form, zoom                                                                                | P06, P07, `D-RUN-APPROVAL`            |
| `ValueItem`, `ValueHistory`         | One value                                                                                                        | P06                                   |
| `CalculationView`                   | Steps with links                                                                                                 | P12, P14, P17                         |
| `CitationCard`                      | Source, page, year, quote, state                                                                                 | P12, P17                              |
| `StatementView`                     | One statement of an answer                                                                                       | P17                                   |
| `ProposalCard`                      | Now, new, reason, decision                                                                                       | P17                                   |
| `ProviderFacts`                     | Provider, country, model, storage time                                                                           | P25, `D-AI-CONSENT`, `D-RUN-APPROVAL` |
| `CostMeter`                         | Used, reserved, limit                                                                                            | P16, P25                              |
| `DocumentPicker`                    | Search and choose documents; gets a query function                                                               | `D-RUN-APPROVAL`, freeze panel        |
| `MachineMark`                       | "Made by AI" or "Read by machine"                                                                                | P06, P07, P17                         |

An internal page shows each component with all states, in both themes and languages. Only `vite build --mode components` builds it, into `ui/build/components`. It is not in the production build: `ui/scripts/checkDesign.ts` searches `dist/` for its title, and must find the title in the build of the page. A new component gets its samples in `app/componentPage`. `ci/component-page.sh` opens the page in a real browser behind the image `web`, with its server and its headers. Only the folder with the pages is another one. It also makes the pictures of [part 10, section 14.3](10-testing-and-quality.md#143-comparison-with-the-reference-design).

### 15.3 Token use

Token names: [README, section 15](README.md#15-ui-pages). Rules: a component uses only these names; both themes set the same names. CI fails if a file in `src` has a colour value outside `tokens.css`, uses a name that does not exist, or sets in one CSS rule a text colour and a ground that `design/pairs.ts` does not list as a pair (`ui/lint/tokenUse.ts`). If the ground comes from another rule, the author adds the pair, and axe (T-A11-01) checks the page. `tokens.css` is a copy of `design/brand/tokens.css`, byte by byte, and a test compares them. The one name of ours that is no token is `--ground`: the colour behind a part of the page. A CSS file can also read two names that React Aria sets: `--trigger-width`, the width of the field above an open list, and `--visual-viewport-height`, the height above the keyboard of a phone. A test calculates the contrast of all text and background pairs that `design/pairs.ts` lists: 4.5:1 for text, 3:1 for large text, icons, borders of inputs and the focus ring, in both themes. A placeholder value has the mark `TEST-ONLY`, and the production build refuses this mark.

---

## 16. Forms

No form library. A small hook `useRecordForm` does the same for each form. It is in `design/forms`, with `RecordForm` (summary, `fieldset`, question of rule 7) and `SaveButton`. The form gives it the limits and the function that sends the call, because `design` does not know `api`:

1. Start values from the record and its `version`. It knows if the input differs ("unsaved").
2. Checks in the browser: needed, length (L23), format, limits. Limits come from `GET /api/public-config`. The server is still the judge.
3. Errors show after leaving a field or at submit, not while typing. If a press on another part takes the focus out of the field, the error comes after the press: else it moves a button away under the pointer, and the press does nothing. The check then looks at the newest value. An error goes away when the person changes the field. Each error is below its field, joined with `aria-describedby` and `aria-invalid`.
4. After a refused submit: a summary at the top with links to the fields gets the focus. The typed input stays.
5. `invalid_field` from the server goes to the field by `fields[].name`. An unknown name goes to the summary. If no field is marked, the summary says "The server refused an entry."
6. While saving: `<fieldset disabled>`, button "Saving...". The request has the version and, for a create call, the idempotency key. After a refused or lost call the key stays the same, and after a good answer the form has a new one.
7. Leaving with unsaved input asks: "Leave without saving?" This counts for each way to another page: a button of the form, a link, and "Back" of the browser. A jump of the app itself does not ask, for example at the end of a login. For a reload or a closed tab, the browser asks with its own words. A lock does not ask. Another jump ends the way that asks or waits, also a link to the page that is open. While the form is saved, the way out waits for the answer, and the form says "This is saved first. Then you go on." ("Zuerst wird gespeichert. Danach geht es weiter."). After a good answer it goes on without a question, and after a refused one it asks. A save has the time limit of "Lock now" (section 4), 10 seconds (T); then the form says that the server cannot be reached.

There is no draft in browser storage. Fields that hold vault data, and the fields of the recovery key, have `autocomplete="off"`, so the browser does not offer them later. This is a request to the browser, not a guarantee. The one exception is the vault code (section 5). Each text field, search field, text area and combo box has `spellcheck="false"`, because the spell check of some browsers sends the typed text to the vendor of the browser.

**Money input:** accepts `1234.5`, `1'234.50`, `1’234.50` and `1234,50`. It refuses `1.234,50` with "Write the amount like 1'234.50", because the meaning is not sure. The result is a decimal text with a point.

---

## 17. Languages and formats

- **Library:** Lingui 6, messages compiled at build time. It passes the CSP without `eval` (spike 1 and `ci/component-page.sh`). Second choice: i18next.
- **Files:** `src/i18n/locales/en.po` and `de.po` with fixed keys. The folders `en` and `de` beside them hold the texts that come with their page: `unlockTexts.po`, `setupTexts.po`, `settingsTexts.po` and `documentsTexts.po`. A page and its texts load together, and a change of the language loads them again. A test finds a key that is used without its texts. Pack texts in `src/packs/ch-zh-tax/<lang>.ts`. Pack texts are plain texts without variables or plural forms, because the pack interface delivers `Record<string, string>`.
- **Choice:** before the login `docvault.lang`, then the browser language, then `de`. After the login the value of the account wins. The switch works without a reload and sets `<html lang>`.
- **The texts of the other language do not come:** at once after a fault, or 10 s (T) after the press, the page says it in both languages: "The page cannot change the language now. Try it again." (de: "Die Seite kann die Sprache jetzt nicht wechseln. Versuchen Sie es noch einmal."). The text stands below the language buttons, in the header or in the footer. In the header the buttons do not move, so that a second press meets the same one. A screen reader hears each sentence in its language. When the person has gone to another page with these buttons before the 10 s end, that page shows the text. On a page without them, for example after a login, nobody says it, and no later page shows it. A message "preferences" of another tab does not end a press that still waits: it can be about the theme only. The page stays usable, keeps its language and stores no choice, else the next start would wait for the same texts. Texts that come later change nothing. The next press tries again with a second copy of the texts, because Chromium keeps a failed import. This is also so when two presses waited for the same copy. When both copies failed there, only a new load of the page helps. This text and X7 (section 14.7) are never there together: X7 stands only as long as the app shows no page, and the buttons are a part of a page.
- **Keys:** `page.<name>.*`, `action.*`, `state.<record>.<state>`, `value.*`, `job.*`, `log.*`, `error.<code>`, `failure.<code>`, `field_error.<code>`, `dialog.<name>.*`, `nav.*`, `list.*` (tables and lists), `unit.*`.
- **CI fails** if a key is missing in one language, if a code of README 10.3, 11.1, 11.2 or 18 has no text, or if a component has a fixed text.
- **German:** Swiss spelling without `ß`, polite form "Sie", gender-neutral words where they are short. **English:** British spelling, simple words.
- German texts are often about one third longer (T for the layout). Buttons grow; they never cut text.
- Text from a document, a quote or an official field name has `lang="de"`, so a screen reader speaks it correctly.

| Data      | Format in both languages                                          | Rule                                                                                                                                                              |
| --------- | ----------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Amount    | `CHF 1'234.50`, minus `-` before the number                       | Own formatter on the decimal text. The browser function uses another apostrophe and needs a number type. At least 2 decimals; more stay, because no digit is lost |
| Date      | `31.12.2026`                                                      | Own formatter                                                                                                                                                     |
| Time      | `31.12.2026, 14:05`, time zone of the device                      | 24 hours                                                                                                                                                          |
| Percent   | `12.5%`                                                           |                                                                                                                                                                   |
| File size | `1.2 MB` (1 MB = 1,000,000 bytes)                                 | Below 1 MB in whole `kB`, below 1 kB in `B`                                                                                                                       |
| AI cost   | from micro-CHF, 2 decimals, below one Rappen "less than CHF 0.01" | Rounded to the nearest Rappen. Exactly 0 is `CHF 0.00`                                                                                                            |
| Missing   | `—`, read out as "no value"                                       |                                                                                                                                                                   |

**Words of the UI**

| en               | de                          | Never                |
| ---------------- | --------------------------- | -------------------- |
| vault            | Tresor                      | account, folder      |
| unlock / lock    | entsperren / sperren        | log in for the vault |
| log in / log out | anmelden / abmelden         |                      |
| vault code       | Tresorcode                  | password, PIN        |
| recovery key     | Wiederherstellungsschlüssel | backup password      |
| fill guide       | Ausfüllhilfe                | tax return form      |
| frozen copy      | Eingefrorene Kopie          |                      |
| analyst          | KI-Analyst                  | adviser, Berater     |
| official source  | Amtliche Quelle             |                      |
| open question    | Offene Frage                |                      |

**Fixed texts**

| Key                     | en                                                                                                                                                                                                                                               | de                                                                                                                                                                                                                                                                                                    |
| ----------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `warning.all_keys_lost` | If you lose all keys, the data is gone. We cannot help.                                                                                                                                                                                          | Wenn Sie alle Schlüssel verlieren, sind die Daten weg. Wir können nicht helfen.                                                                                                                                                                                                                       |
| `promise.copy`          | If someone copies our database, file storage or backups, they cannot open your documents, even with our server passwords. They can see technical data, for example how many files you have, about how large they are, and when you used the app. | Wenn jemand unsere Datenbank, unseren Dateispeicher oder unsere Backups kopiert, kann er Ihre Dokumente nicht öffnen, auch nicht mit unseren Server-Passwörtern. Er sieht technische Daten, zum Beispiel wie viele Dateien Sie haben, wie gross sie ungefähr sind und wann Sie die App benutzt haben. |
| `promise.no_key`        | We store no key that opens your vault. If you lose all your keys, we cannot help.                                                                                                                                                                | Wir speichern keinen Schlüssel, der Ihren Tresor öffnet. Wenn Sie alle Schlüssel verlieren, können wir nicht helfen.                                                                                                                                                                                  |
| `promise.session`       | Your vault is open only during your session, and for a job that you started.                                                                                                                                                                     | Ihr Tresor ist nur während Ihrer Sitzung offen und für einen Auftrag, den Sie gestartet haben.                                                                                                                                                                                                        |
| `promise.ai`            | Text that goes to an AI provider follows the storage rules of this provider. We show them before you agree.                                                                                                                                      | Für Text, der an einen KI-Anbieter geht, gelten die Speicherregeln dieses Anbieters. Wir zeigen sie, bevor Sie zustimmen.                                                                                                                                                                             |
| `guide.note`            | Working paper, not a tax form                                                                                                                                                                                                                    | Arbeitspapier, kein Steuerformular                                                                                                                                                                                                                                                                    |
| `overview.note`         | This is not a tax calculation.                                                                                                                                                                                                                   | Das ist keine Steuerberechnung.                                                                                                                                                                                                                                                                       |
| `analyst.unknown`       | I do not know.                                                                                                                                                                                                                                   | Das weiss ich nicht.                                                                                                                                                                                                                                                                                  |
| `analyst.ai_note`       | You talk to an AI. It can be wrong.                                                                                                                                                                                                              | Sie sprechen mit einer KI. Sie kann sich irren.                                                                                                                                                                                                                                                       |
| `value.unknown_name`    | Name not known                                                                                                                                                                                                                                   | Name nicht bekannt                                                                                                                                                                                                                                                                                    |
| `value.request`         | Request (request ID)                                                                                                                                                                                                                             | Anfrage (request ID)                                                                                                                                                                                                                                                                                  |

---

## 18. Error texts

The server sends a code, the UI has the sentence. A sentence says what happened, what it means for the data, and what to do. Request ID only under "Details". The German texts are written in the translation file with the same meaning.

### 18.1 API codes

| Code                                                | Text (en)                                                                                                                                       | Place                                      |
| --------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------ |
| `network`                                           | The server cannot be reached. Check your connection.                                                                                            | Part or X1                                 |
| `malformed_request`, `internal_error`, unknown code | Something went wrong. Try again. If it happens again, give the operator the number under "Details".                                             | Part                                       |
| `invalid_field`                                     | Check the marked fields.                                                                                                                        | Form                                       |
| `login_required`                                    | Your login ended. Log in again.                                                                                                                 | P01                                        |
| `role_missing`                                      | This page does not exist.                                                                                                                       | P32                                        |
| `origin_refused`                                    | The request was refused for safety. Load the page again.                                                                                        | Part                                       |
| `fresh_check_required`, `check_expired`             | Confirm again with your key.                                                                                                                    | `D-FRESH-CHECK`                            |
| `fresh_login_required`                              | Log in again to confirm that it is you.                                                                                                         | P27                                        |
| `consent_required`, `consent_outdated`              | This needs your consent for the AI provider. / The provider changed. Agree again.                                                               | `D-AI-CONSENT`                             |
| `not_found`                                         | This does not exist, or it was deleted.                                                                                                         | Page                                       |
| `method_not_allowed`                                | As `internal_error`                                                                                                                             | Part                                       |
| `version_conflict`                                  | This was changed in another window or on another device.                                                                                        | `D-CONFLICT`                               |
| `state_conflict`                                    | This is not possible any more. The page was loaded again.                                                                                       | Notice                                     |
| `idempotency_conflict`                              | This was sent already with other content. Open the form again.                                                                                  | Form                                       |
| `vault_exists`                                      | You already have a vault.                                                                                                                       | Goes to `/`                                |
| `vault_setup_incomplete`                            | Finish the set-up of your vault first.                                                                                                          | P02                                        |
| `method_list_damaged`                               | The list of your keys was changed in a wrong way. Nothing was done. Contact the operator.                                                       | P03, P23, notice bar                       |
| `key_change_running`                                | New keys are being set. Try again in a few minutes.                                                                                             | P23, also at the test of a new code or key |
| `key_change_stopped`                                | The change of the keys has stopped. Nothing was deleted, and your keys work. You cannot change a key now. Contact the operator.                 | P23, also at the test of a new code or key |
| `old_key_missing`                                   | This entry cannot be read now, so it cannot be changed. Nothing was deleted. Contact the operator.                                              | P23                                        |
| `vault_content_damaged`                             | The name and the persons of your vault cannot be read. Enter them again and save. Then change the key again. Do not lock the vault before that. | At the test of a new code or key           |
| `used_in_frozen_return`                             | A frozen return uses this.                                                                                                                      | `D-DELETE`                                 |
| `values_not_checked`                                | Check these values first.                                                                                                                       | P12                                        |
| `account_closing`                                   | Your account is being deleted.                                                                                                                  | P27                                        |
| `file_too_large`                                    | This file is larger than 50 MB.                                                                                                                 | Upload                                     |
| `media_type_refused`, `size_mismatch`               | The file was not sent completely. Send it again.                                                                                                | Upload                                     |
| `unlock_failed`                                     | This key does not open your vault.                                                                                                              | P03                                        |
| `method_test_failed`                                | The new key did not pass the test. It is not used.                                                                                              | P02, P23                                   |
| `file_type_refused`                                 | Only PDF, JPEG and PNG are possible.                                                                                                            | Upload                                     |
| `too_many_files`                                    | Max 100 files at once.                                                                                                                          | Upload                                     |
| `vault_full`                                        | Your vault is full. Delete documents, or export and delete old years.                                                                           | Upload                                     |
| `too_many_documents`                                | Choose max 50 documents.                                                                                                                        | `D-RUN-APPROVAL`                           |
| `year_not_supported`                                | The app cannot prepare a return for this year.                                                                                                  | P09, P12                                   |
| `vault_locked`                                      | Your vault is locked.                                                                                                                           | P03                                        |
| `too_many_requests`                                 | Too many tries. Wait 0 minutes. Without `Retry-After`: Too many tries. Wait some minutes.                                                       | Part                                       |
| `vault_full` on P05, until delete and export exist  | This file does not fit into your vault any more. At the top of the panel: A file does not fit into your vault any more. (page P05)              | Upload                                     |
| `too_many_files` of the service on P05              | Too many of your files are still on their way. Choose this file again later. (page P05)                                                         | Upload                                     |
| `too_many_requests` for the content of an upload    | The reason is room in the vault, not the number of tries. The row of the file has its own text (page P05)                                       | Upload                                     |
| `ai_limit_reached`                                  | The monthly AI limit is reached.                                                                                                                | P16, P25                                   |
| `vault_capacity_reached`                            | Too many vaults are open at the moment. Try again in a few minutes.                                                                             | P03                                        |
| `service_unavailable`                               | The service is not ready. Your data is not lost.                                                                                                | Part, X2                                   |
| `login_service_unavailable`                         | The login service does not answer.                                                                                                              | X3                                         |

### 18.2 Failure codes of jobs

| Code                                         | Text (en)                                                                                                                                | Button            |
| -------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- | ----------------- |
| `virus_found`                                | A virus was found. The file can only be deleted.                                                                                         | Delete            |
| `signatures_too_old`                         | The virus scan is not ready. The app tries again by itself.                                                                              | -                 |
| `file_type_refused`                          | The content is not PDF, JPEG or PNG.                                                                                                     | Delete            |
| `file_has_password`                          | The PDF, or a file inside it, has a password or is locked against changes. Save it as a new PDF without this lock and send the new file. | Upload            |
| `file_damaged`                               | The file cannot be read. Try to open it on your computer.                                                                                | Download original |
| `too_many_pages`                             | The file has more than 200 pages. Cut it into smaller files.                                                                             | Upload            |
| `page_too_large`                             | One page is too large. Scan it with a smaller size.                                                                                      | Upload            |
| `vault_full`                                 | Your vault has too many pages. The original is safe. Delete documents, or export and delete old years.                                   | Try again         |
| `ocr_failed`                                 | The text could not be read. The original is safe.                                                                                        | Read again        |
| `statement_invalid`                          | The data of the bank statement is not complete. The app read the text instead.                                                           | Open              |
| `consent_missing`                            | There is no consent for the AI provider.                                                                                                 | Add consent       |
| `ai_limit_reached`                           | The monthly AI limit is reached.                                                                                                         | Open AI settings  |
| `job_budget_reached`                         | The work was larger than its budget. Choose fewer documents.                                                                             | Ask again         |
| `ai_provider_unavailable`                    | The AI provider does not answer.                                                                                                         | Try again         |
| `ai_request_refused`                         | The AI provider refused the request.                                                                                                     | Try again         |
| `answer_invalid`, `answer_truncated`         | The answer of the AI was not usable.                                                                                                     | Try again         |
| `agent_step_limit`                           | The question needs too many steps. Ask a smaller question.                                                                               | Ask again         |
| `job_timeout`                                | The work took longer than 30 minutes.                                                                                                    | Try again         |
| `isolation_not_proven`, `second_key_refused` | The app stopped the work for safety. The operator is informed.                                                                           | -                 |
| all others                                   | A technical error. The original is safe.                                                                                                 | Try again         |

### 18.3 Field codes

The text is below the field. An unknown code shows the text of `invalid_field`.

| Code           | Text (en)                        |
| -------------- | -------------------------------- |
| `required`     | Fill in this field.              |
| `too_long`     | This text is too long.           |
| `too_large`    | This value is too large.         |
| `too_small`    | This value is too small.         |
| `wrong_format` | This entry has a wrong form.     |
| `not_allowed`  | This entry is not possible here. |

---

## 19. Accessibility

Goal: WCAG 2.1 AA (NFR-65). We do not claim conformance before a person tested it.

1. **Keyboard:** everything works without a pointer. Focus is always visible (`--color-focus`, min 2 px). No keyboard trap, also in the page viewer.
2. **Single-letter keys** work only while the focus is in the list that they belong to (2.1.4).
3. **Structure:** one `h1` per page, `header`, `nav`, `main`; lists and tables are real ones. Tables have captions.
4. **Meaning without colour:** icon and word for each state (1.4.1).
5. **Contrast:** section 15.3.
6. **Zoom and spacing:** 200% text and 320 px width without loss; text spacing of 1.4.12 cuts nothing.
7. **Touch targets:** min 44 x 44 px (T) for main actions, 24 x 24 px (T) for all others with space between them.
8. **Live regions** (`LiveRegions`, around the whole app): one polite region for results ("Saved", "0 hits", step changes) and one assertive region for the lock warning and errors that stop work. Poll results are announced only if the user waits for them on this page.
9. **Page images** have the name "Page 1, image" and the text form beside them. A mark is announced with its value.
10. **Time limits (2.2.1):** the idle time can be extended with one key. The total time cannot be extended without a key, for safety. "Unlock again now" keeps the page. If this fits the exception of 2.2.1: not verified, an expert should check.
11. **Motion:** `prefers-reduced-motion` turns off all movement. Tokens `--motion-*` become 0.
12. **High contrast mode** of the system (`forced-colors`) keeps borders, focus and icons.
13. **Key input:** pasting is permitted. The vault code has one field with a label, and "Show" says its state. Each group of the recovery key has a name ("Group 1 of 9"), and errors name the group.
14. **Dragging** is never the only way (upload, split, panes).

Tests: axe on each page, state, theme and language; keyboard flows; a manual test with a screen reader in German and English before the MVP ends. Details: [10](10-testing-and-quality.md).

---

## 20. Performance budgets

All (T). Measured on the production build with a `TEST-` vault. Device class: a normal laptop, and a phone with 4 times slower CPU and 10 Mbit/s.

| Item                                                   | Budget                                                                                                                            |
| ------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------- |
| `start` chunk with one language, compressed JavaScript | 200 kB. 165 kB on 31.12.2026, after the shell of a logged-in person left it (199 kB before)                                       |
| Each other chunk, compressed                           | 60 kB; `setup` 80 kB because of the QR code                                                                                       |
| All CSS, compressed                                    | 40 kB                                                                                                                             |
| Fonts                                                  | max 3 files, 150 kB, from our origin: Archivo (Latin with the width axis, more Latin letters without it) and Martian Mono (Latin) |
| Welcome page visible (LCP)                             | 2.5 s on the phone                                                                                                                |
| Reaction to a key or click (INP)                       | 200 ms                                                                                                                            |
| Moving of content while loading (CLS)                  | 0.1                                                                                                                               |
| Unlock click to home page, from the sent form          | 5 s with a full vault (L63), 1.5 s with 100 documents                                                                             |
| Document list and search, click to rows                | 700 ms (server 500 ms, L62)                                                                                                       |
| First page image visible                               | 1.5 s on the laptop                                                                                                               |
| Next value after "Check"                               | Focus moves in 100 ms, the saving goes on behind it                                                                               |
| Memory of page images                                  | max 12 full pages                                                                                                                 |
| Page cleared after a lock                              | 1 s                                                                                                                               |
| Polling                                                | max 1 request per 3 s, 0 in a hidden tab                                                                                          |

CI fails if a chunk is over its budget: `ui/scripts/checkBudgets.ts` reads each production build (T-PER-07). It counts with the gzip level of `web/nginx.conf`. The start is `theme.js`, the first module, all modules that it imports at once, and the larger of the two languages. The script also refuses a source map and a file without a hash in its name, except `index.html`, `theme.js` and the licence texts. The build also prints how much each library and each folder of ours needs in the start, so a person sees early what fills it (`ui/scripts/startParts.ts`). These numbers are only a help: each part is compressed alone. The other numbers are measured in part 10 and reported, not guessed.

---

## 21. Browser security

The headers are set by `web` ([09](09-build-deploy-operate.md)). The UI needs exactly this policy and must work with it:

```text
default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' blob:;
font-src 'self'; connect-src 'self'; manifest-src 'self'; base-uri 'none';
form-action 'self'; frame-ancestors 'none'; object-src 'none';
require-trusted-types-for 'script'
```

- `Permissions-Policy`: `camera=(self)` only for the QR scan and `clipboard-write=(self)` only for the "Copy" buttons, everything else off.
- `Referrer-Policy: no-referrer`, `X-Content-Type-Options: nosniff`, `Cross-Origin-Opener-Policy: same-origin`.
- If the login needs a `form-action` or a redirect to the Keycloak host: it is a page load of `/api/auth/login`, not a form. So no exception is planned (not verified in all browsers).
- The page `index.html` is `no-store`; files with a hash in the name are kept for a year.
- A part of React Aria adds a `<style>` element at run time, which this policy blocks. The rule goes into our CSS. The policy is not made weaker.
- `index.html` has the element `<meta id="react-aria-pressable-style">`. If an element with this ID exists, React Aria does not add its style; the same rule is in `ui/src/design/base.css`. The ID is internal to the library, so `ui/src/design/reactAria.test.tsx` checks both at each update.
- On an iPhone, React Aria adds one more `<style>` element while a dialog, a list or a menu is open. `ui/scripts/scrollStyle.ts` takes it out of the build, and the rule is in `base.css`. If an update of the library changes this place, the build is red.
- Trusted Types works with React, Lingui and the buttons, links, fields, lists, dialogs, menus, tabs and tooltips of React Aria: `ci/component-page.sh` and `ci/browser-set.sh` find no report in Chromium. Other components of React Aria: not verified until their samples are on the component page. Only this last directive may be removed, with a note in the pull request.
- No service worker, no analytics, no error service, no CDN, no source maps on the server.
- Vite in development needs a weaker policy. So browser tests run against the production image.

---

## 22. Reuse

From [code-spire](https://github.com/artyomsv/code-spire), folder `spire-ui`, commit `992eb3a85c14779ce81e61636064776f7db4d022`, licence FSL-1.1-ALv2, same owner. Copied files get a note with path and commit.

| File there                                         | Use here                                   | Change                                                                                                                                                          |
| -------------------------------------------------- | ------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `src/auth.ts`                                      | `api/apiFetch.ts`, `session/returnPath.ts` | Only: marker header, status 499, "first caller wins", return path. One session prefix instead of three. Browser paths instead of hash paths. No automatic login |
| `src/queryClient.ts`                               | `api/queryClient.ts`                       | Retry rule of 3.2                                                                                                                                               |
| `src/liveCache.ts`, function `noticeLive`          | `api/changes.ts`                           | Polling instead of a socket                                                                                                                                     |
| `src/hooks/useListParams.ts`                       | `api/useListState.ts`                      | Only page and sort in the URL. Filters and text in the memory store. `useDebounced` as it is                                                                    |
| `src/test/queryWrapper.tsx`, `src/vitest.setup.ts` | `test/`                                    | As they are                                                                                                                                                     |
| `src/money.ts`                                     | `i18n/format.ts`                           | Only the rule "unknown is `—`"                                                                                                                                  |

Not reused: the look, the stylesheet, the dialogs, the page components.

---

## 23. Trace

| Requirement                         | Pages                                      |
| ----------------------------------- | ------------------------------------------ |
| FR-01, FR-12                        | P01                                        |
| FR-02, FR-03, FR-05, FR-11, FR-17   | P02, P03, P23                              |
| FR-04, FR-14, FR-18                 | P23, `D-FRESH-CHECK`                       |
| FR-06, FR-15                        | Shell, `D-LOCK-WARNING`, P24               |
| FR-09                               | P26                                        |
| FR-10                               | `D-DELETE`, P05, P06, P09, P14             |
| FR-13                               | P22 to P27                                 |
| FR-16                               | P27                                        |
| FR-20, FR-24, FR-32 to FR-35, FR-41 | P05, P04, P21                              |
| FR-22, FR-23, FR-26 to FR-28        | P06                                        |
| FR-25                               | P07                                        |
| FR-30                               | P11, P04                                   |
| FR-40, FR-42                        | P08                                        |
| FR-50 to FR-53, FR-55               | P19, P20, P28, P29                         |
| FR-60 to FR-66                      | P16, P17, `D-RUN-APPROVAL`, `D-AI-CONSENT` |
| FR-67                               | P18                                        |
| FR-71, FR-92                        | P25, P16                                   |
| FR-80 to FR-83, FR-89               | P12, P13, P14                              |
| FR-87, FR-88                        | P10, P15                                   |
| FR-90, FR-91                        | P21, P30                                   |
| NFR-31, NFR-32                      | P31, P25, P16                              |
| NFR-64, NFR-65, NFR-67, NFR-68      | Sections 4, 17 to 21                       |

Later: FR-07 (invite a member) gets a block in P22 and the purpose `INVITE_MEMBER`. FR-43, FR-68, FR-69 and FR-84 to FR-86 have no page yet.

---

## 24. Open points

| Point                                                                                                                                                                                                                                                                           | Until then                                                                                                                                       |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------ |
| D6 host names, D13 name                                                                                                                                                                                                                                                         | Text key `app.name`                                                                                                                              |
| D14: finish an import after the lock                                                                                                                                                                                                                                            | Base rule: "Waits for unlock". If the answer is yes, only the texts of P03, P04, P05 and "Lock everywhere" change. No page and no state is added |
| Spike 1: filling by other password apps, in Firefox and on Android. No result yet ([record](../spikes/spike-1-vault-code.md))                                                                                                                                                   | Pasting and typing always work. The page names no password app                                                                                   |
| React Aria and the CSP: lists and dialogs in Safari on an iPhone. Lingui and the components on the component page have no report in Chromium                                                                                                                                    | Slice 2                                                                                                                                          |
| QR code: uqr 0.1.3 draws it and passes the CSP (spike 1, [record](../spikes/spike-1-vault-code.md)). qr 0.7.2 reads it, in CI only from a drawn picture. Open: a real camera, real paper, glare and dim light. A report about the library names the last two as its weak points | Typing the key always works. The owner tests it with paper on a phone and a laptop                                                               |
| HEIC photos                                                                                                                                                                                                                                                                     | Refused with help text                                                                                                                           |
| Several photos of one paper become several documents. There is no "join"                                                                                                                                                                                                        | The upload panel says: "Scan a letter with several pages to one PDF."                                                                            |
| The vault can lock while the user types in ZHprivateTax, because this is no activity for the app                                                                                                                                                                                | Warning, and return to the same field                                                                                                            |
| Number format for "Copy" on P12                                                                                                                                                                                                                                                 | Part 07                                                                                                                                          |

---

## 25. Build slices

Each pull request brings its texts in both languages, light and dark, phone and desktop, and an axe test for new pages. "Needs" names slices of this list; "Server" names the build step of architecture.md 4.12. CI does the checks.

| No. | Slice                                                                                                                                                                                             | Needs  | Server       | Acceptance check                                                                                                                                                                                                      |
| --- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------ | ------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1   | Project: Vite, React, strict TypeScript, linter with the import rules of 2.2, Vitest, production image with the CSP of section 21; Lingui with `en` and `de`; formatters for money, date and size | -      | 2a           | An import from one feature to another fails in CI. The start page has 0 CSP reports in the production image, in both languages. A missing German key fails CI. `"1234.5"` gives `1'234.50`; a missing value gives `—` |
| 2   | Tokens with placeholder values, `theme.js`, primitives `Button`, `TextField`, `Dialog`, `SidePanel`, `Table`, component page                                                                      | 1      | 2a           | The contrast test passes for all pairs in both themes. The dialog test proves focus in, Escape and focus back. 0 CSP reports, or the reason is written down                                                           |
| 3   | `apiFetch`, generated types, `ApiError`, texts for all codes, X1 to X6, error boundaries                                                                                                          | 2      | 2b           | A test goes through all codes of README 11.2: each has a text and the reaction of 3.4. An error with a `CANARY-` text leaves nothing in the console                                                                   |
| 4   | Router, guard, shell, navigation, P01, P31, P32                                                                                                                                                   | 3      | 2b           | A table test covers each `appState` with each `needs` and gives the right page. After a login, the user is back at the wanted path; a foreign address as return path is ignored                                       |
| 5   | P02 steps 1 to 3: vault code, form for password apps, test from an empty field, unlock key, start again                                                                                           | 4      | 2c           | Test values of part 01 give the same bytes. A wrong check group is refused before a request. The vault code becomes `ACTIVE`. Its text and its bytes are in no request body, storage or URL                           |
| 6   | P02 steps 4 to 6: recovery key by typing, print sheet, continue later                                                                                                                             | 5      | 2c           | One wrong character is refused before a request. After a reload in step 5, a new key is shown and the old one does not work. The print view holds only the sheet                                                      |
| 7   | P03 with vault code and recovery key; QR scan if the library passes; offer after recovery                                                                                                         | 6      | 2c           | Unlock in a new browser profile with the recovery key only. All states of the P03 table are shown with fake answers                                                                                                   |
| 8   | Lock: `lockPage`, timers, `D-LOCK-WARNING`, activity rule, channel, polling loop                                                                                                                  | 7      | 2c           | Two tabs hold a `CANARY-` record. After "Lock now" in one, the text is in no DOM, storage, URL or query cache of both. Polling alone for the idle time locks the vault                                                |
| 9   | P05 with upload panel, list and `D-DELETE`; P04 empty state                                                                                                                                       | 8      | 2d           | Upload of 5 `TEST-` files, one too large and one of a wrong type: 3 are stored, 2 show one clear reason each. No file name is in a URL                                                                                |
| 10  | P22, P23, P24, P21 (log), `D-FRESH-CHECK`                                                                                                                                                         | 8      | 2e           | The old vault code works until the new one passes its test, and not after it. A replacement needs a new check. No button removes a key alone. The other browser is locked after the replacement                       |
| 11  | P26, P27 with the waiting time and cancel                                                                                                                                                         | 10     | 2f           | Export needs a new check. An account without a key goes to `CLOSING`, shows the date, and "Cancel" brings it back                                                                                                     |
| 12  | Job states in P04, P05 and P21, time estimate, P30                                                                                                                                                | 9, 10  | 3a           | Each failure code of README 10.3 shows its text and button. After a lock, the unlock page shows the number of waiting tasks                                                                                           |
| 13  | P06 viewer only: images, text form, zoom, original download                                                                                                                                       | 9      | 3b           | After a lock there are 0 `blob:` URLs. At 320 px, image and text are one below the other                                                                                                                              |
| 14  | P08 and the filters of P05                                                                                                                                                                        | 13     | 3c           | Search text and filters are in no URL, title or history state. Back restores them, a reload does not                                                                                                                  |
| 15  | P25 and `D-AI-CONSENT`                                                                                                                                                                            | 10     | 3d           | Consent needs a fresh check and shows provider, country and storage time. Taking it back works with a locked vault                                                                                                    |
| 16  | Values in P06: details, list, keyboard flow, history, `D-CONFLICT`                                                                                                                                | 13, 15 | 3e           | 20 `TEST-` values are checked with the keyboard only. A change in a second tab opens the conflict dialog, and nothing is lost                                                                                         |
| 17  | P07 and the duplicate bar                                                                                                                                                                         | 16     | 3f           | A cut can be set and removed with the keyboard. The sent ranges cover all pages once                                                                                                                                  |
| 18  | P19, P20, then P28, P29                                                                                                                                                                           | 4      | 4a           | Without the role, the admin paths show P32. "Approve" is off until all four points are set. P20 opens at a page and marks a quote                                                                                     |
| 19  | P16 with `D-RUN-APPROVAL`, then P17, then P18                                                                                                                                                     | 16, 18 | 4b, 4d       | No run starts without the approval dialog. An answer with HTML, an image or a link in its text shows plain text. A withdrawn source shows the warning                                                                 |
| 20  | P09, P10, P11 with the pack registry and pack texts, then P12, P13, P14; P15 last (S)                                                                                                             | 16, 18 | 4c, 5a to 5c | A field with an unchecked value has no Copy button and is not "ready". Unchecked values are not in a total of P10; a list of P13 counts them below its total. A test finds no tax word in the core folders            |

Slices 9, 10, 18, 19 and 20 are made of several pull requests, one per page, in the order of the table. Each one has the acceptance check for its page.
