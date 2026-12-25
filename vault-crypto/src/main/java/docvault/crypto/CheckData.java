package docvault.crypto;

import java.util.UUID;

/** Writes the check data (AAD) of each lock context by the table of part 01, section 4.3. */
final class CheckData {

    private CheckData() {}

    static byte[] of(LockContext context) {
        return switch (context) {
            case LockContext.Content content ->
                    head(
                                    Label.LOCK_CONTENT,
                                    content.vaultId(),
                                    content.recordType(),
                                    content.recordId(),
                                    content.part().text())
                            .integer(content.recordVersion())
                            .toBytes();
            case LockContext.DataKey dataKey ->
                    head(
                                    Label.LOCK_DATA_KEY,
                                    dataKey.vaultId(),
                                    dataKey.recordType(),
                                    dataKey.recordId(),
                                    dataKey.part().text())
                            .integer(dataKey.recordVersion())
                            .integer(dataKey.epoch())
                            .toBytes();
            case LockContext.OldVaultKey old ->
                    head(
                                    Label.LOCK_OLD_VAULT_KEY,
                                    old.vaultId(),
                                    "old_vault_key",
                                    old.vaultId(),
                                    "key")
                            .integer(old.oldEpoch())
                            .integer(old.newEpoch())
                            .toBytes();
            case LockContext.ResultSecret secret ->
                    head(Label.LOCK_RESULT_SECRET, secret.vaultId(), "job", secret.jobId(), "key")
                            .integer(secret.epoch())
                            .toBytes();
            case LockContext.Result result -> of(result);
            case LockContext.Session session -> of(session);
        };
    }

    private static byte[] of(LockContext.Result result) {
        return head(Label.LOCK_RESULT, result.vaultId(), "job_result", result.jobId(), "result")
                .integer(result.attempt())
                .text(result.jobType())
                .integer(result.number())
                .toBytes();
    }

    private static byte[] of(LockContext.Session session) {
        return head(
                        Label.LOCK_SESSION,
                        session.vaultId(),
                        "vault_session",
                        session.sessionId(),
                        "session")
                .text(session.sub())
                .text(session.sid())
                .integer(session.epoch())
                .time(session.totalEndsAt())
                .toBytes();
    }

    private static Encoding head(
            Label label, UUID vaultId, String recordType, UUID recordId, String part) {
        return Encoding.of(label)
                .u8(Suite1.FORMAT_VERSION)
                .u8(Suite1.SUITE)
                .id(vaultId)
                .text(recordType)
                .id(recordId)
                .text(part);
    }
}
