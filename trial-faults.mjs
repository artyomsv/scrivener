const MAIN = "vault-service/src/main/java/docvault/service/vault/";
const RECORDS = `${MAIN}LockedRecords.java`;
const CHANGES = `${MAIN}VaultChanges.java`;

export const tests = [
  [
    ":vault-service:testServices",
    "docvault.service.vault.Vault*",
    "docvault.service.vault.Damaged*",
    "docvault.service.vault.Replace*",
    "docvault.service.web.IsolationTest",
    "docvault.service.period.*",
  ],
];

export const faults = {
  "0 no fault": [],
  "1 a readable frame in locked_content": [
    [
      RECORDS,
      "row.test(SUITE.lock(key, content, context(vault, name)))",
      "row.test(java.nio.ByteBuffer.allocate(content.length + 1).put((byte) 1).put(content).array())",
    ],
    [
      RECORDS,
      "byte[] opened = SUITE.open(key, envelope, context(vault, name));",
      "byte[] opened = envelope[1] == 0 && envelope[2] == 0 && envelope[3] == 0 && envelope[4] == 0 ? java.util.Arrays.copyOfRange(envelope, 1, envelope.length)" +
        " : SUITE.open(key, envelope, context(vault, name));",
    ],
  ],
  "2 a content of a newer build counts as damaged": [
    [
      RECORDS,
      "\n                    && fault.reason() == NotOpened.Reason.NOT_OPENED) {",
      "\n                    && fault.reason() != null) {",
    ],
  ],
};
