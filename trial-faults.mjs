const S = "vault-service/src/main/java/docvault/service/";
const U = `${S}vault/SetUpRelock.java`, M = `${S}vault/MethodLabels.java`, A = `${S}vault/ActiveRelock.java`;
const OV = `${S}session/OpenVault.java`, L = `${S}vault/LockedRecords.java`, VL = `${S}session/VaultLock.java`;
const SK = `${S}session/dao/SessionKeyDao.java`;
const RAW = [OV, "    public byte[] lockOldKey(OpenVault old) {", "    public byte[] raw() {\n        return vaultKey.copy();\n    }\n\n    public byte[] lockOldKey(OpenVault old) {"];
const leak = (key) => [A, "        if (hasLostRows) {\n            start.add(", `        byte[] open = ${key}.raw();\n        tx.update(\n                "UPDATE vault.unlock_method SET locked_content = ? WHERE kind = 'VAULT_CODE'",\n                row -> row.setBytes(1, open));\n        if (hasLostRows) {\n            start.add(`];
export const tests = [[":vault-service:testServices", "docvault.service.vault.DamagedInSetUpTest", "docvault.service.vault.KeyChangeTracesTest", "docvault.service.vault.MethodContentTest", "docvault.service.vault.MethodFormatTest", "docvault.service.vault.Replace*", "docvault.service.vault.VaultContentNewKeyTest", "docvault.service.vault.ActiveKeyChangeTest"]];
export const faults = {
  "0 no fault": [],
  "a the key of a damaged label stays": [[U, "        labels.deleteKeysOfDamaged(tx, vault.ref(), old, staying.methods());\n", ""]],
  "b the key of a label that waits goes too": [[M, "if (label.content().isEmpty() && !label.isOldKeyMissing()) {", "if (label.content().isEmpty()) {"]],
  "c an unknown format counts as damaged": [[L, "&& fault.reason() == NotOpened.Reason.NOT_OPENED;", "&& fault.reason() != null;"]],
  "d the old key is open in a table": [RAW, leak("old")],
  "e the new key is open in a table": [RAW, leak("next")],
  "f no log line for an ended session": [[VL, "        logged(tx, keys.deleteOthers(tx, vault, name.lookupId()));", "        keys.deleteOthers(tx, vault, name.lookupId());"]],
  "g another reason in the log line": [[SK, "ELSE 'METHOD_REMOVED' END AS reason", "ELSE 'IDLE' END AS reason"]],
};
