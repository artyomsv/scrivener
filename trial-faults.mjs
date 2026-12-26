const SERVICE = "vault-service/src/main/java/docvault/service/";
const USE = `${SERVICE}vault/FreshChecks.java`;
const DAO = `${SERVICE}vault/dao/UnlockCheckDao.java`;
const RIGHTS = "vault-service/src/main/resources/db/migration/V9__session_tables.sql";
const WHERE =
  "             WHERE id = ? AND sub = current_setting('docvault.sub') AND sid = ?\n               AND purpose = ? AND state = 'PASSED' AND now() < expires_at";
const where = (text) => [DAO, WHERE, text];

export const tests = [
  [
    ":vault-service:testServices",
    "docvault.service.vault.FreshCheck*",
    "docvault.service.vault.ActionCheck*",
    "docvault.service.vault.Check*",
    "docvault.service.vault.Unlock*",
    "docvault.service.vault.Replace*",
    "docvault.service.vault.dao.UnlockCheckDaoTest",
    "docvault.service.web.I*",
  ],
];

export const faults = {
  "0 no fault": [],
  "a a passed check works two times": [
    where(WHERE.replace("state = 'PASSED'", "state IN ('PASSED', 'USED')")),
  ],
  "b the check of another action is taken": [
    where(WHERE.replace("purpose = ?", "length(?) > 0")),
  ],
  "c1 the check of another login is taken": [
    where(WHERE.replace("sid = ?", "length(?) > 0")),
  ],
  "c2 the check of another user is taken, and the rows are open too": [
    where(
      WHERE.replace("sub = current_setting('docvault.sub')", "true").replace(
        "sid = ?",
        "length(?) > 0",
      ),
    ),
    [
      RIGHTS,
      "CREATE POLICY user_rows ON session.unlock_check FOR ALL TO docvault_app\n  USING (sub = current_setting('docvault.sub', true))\n  WITH CHECK (sub = current_setting('docvault.sub', true));",
      "CREATE POLICY user_rows ON session.unlock_check FOR ALL TO docvault_app\n  USING (true)\n  WITH CHECK (true);",
    ],
  ],
  "d a forgotten check answers 200": [
    [
      `${SERVICE}vault/FreshCheckFilter.java`,
      "if (isGood && FreshChecks",
      "if (!isGood && isGood && FreshChecks",
    ],
  ],
  "e nobody asks for the 2 minutes": [
    where(WHERE.replace(" AND now() < expires_at", "")),
  ],
  "f a refused action uses the check up": [
    [
      USE,
      "checks.use(tx, id, login.sid(), purpose)",
      "java.util.concurrent.CompletableFuture.supplyAsync(() -> sql.asKnownUser(" +
        "login::sub, own -> checks.use(own, id, login.sid(), purpose))).join()",
    ],
    [
      USE,
      "    @Inject\n    FreshChecks(",
      "    @Inject docvault.service.db.Sql sql;\n\n    @Inject\n    FreshChecks(",
    ],
  ],
  "g a repeated request is not known": [
    [
      `${SERVICE}web/Idempotency.java`,
      "request.getCurrent().put(REPEATED, true);",
      "",
    ],
  ],
  "h the action uses a purpose that its annotation does not name": [
    [USE, "if (expected == null || !expected.purposes().contains(purpose)) {", "if (expected == null) {"],
  ],
  "i an action check passes with a wrong unlock key": [
    [
      `${SERVICE}vault/ActionChecks.java`,
      "return ends.fail(tx, request, ErrorCode.UNLOCK_FAILED);",
      "return new Permitted<>(ends.pass(tx, request));",
    ],
  ],
  "j the check value of the method list is not tested before an action": [
    [
      `${SERVICE}vault/ActionChecks.java`,
      "if (lists.check(tx, vault, all, open).isEmpty()) {",
      "if (lists.check(tx, vault, all, open).isEmpty() && all.isEmpty()) {",
    ],
  ],
};
