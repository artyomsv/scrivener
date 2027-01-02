package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * What a person typed about the vault and its keys, for an export (docs/spec/05, section 18.2). It
 * gives no part of a key and no value that a check compares.
 */
@Singleton
public class ListedVault {

    /**
     * One unlock method.
     *
     * @param content empty inside when it does not open. Without a label when nobody gave one
     */
    // holds content
    public record ListedKey(
            UUID id,
            MethodKind kind,
            MethodState state,
            Instant createdAt,
            OpenedRecord<UnlockMethodContentV1> content) {
        @Override
        public String toString() {
            return "ListedKey[" + id + "]";
        }
    }

    /**
     * The vault with its keys, the oldest first.
     *
     * @param content empty when it does not open. Then nobody knows the persons
     */
    // holds content
    public record Household(UUID id, Optional<VaultContentV1> content, List<ListedKey> keys) {
        @Override
        public String toString() {
            return "Household[" + id + "]";
        }
    }

    private static final OpenedRecord<UnlockMethodContentV1> NO_NAME =
            OpenedRecord.whole(new UnlockMethodContentV1(Optional.empty(), Optional.empty()));

    private final VaultContents contents;
    private final UnlockMethodDao methods;
    private final MethodLabels labels;

    @Inject
    ListedVault(VaultContents contents, UnlockMethodDao methods, MethodLabels labels) {
        this.contents = contents;
        this.methods = methods;
        this.labels = labels;
    }

    private static OpenedRecord<UnlockMethodContentV1> keyOf(StoredMethod key) {
        return key.sealedVaultKey()
                .map(SealedVaultKey::publicKey)
                .map(Base64.getEncoder().withoutPadding()::encodeToString)
                .map(text -> new UnlockMethodContentV1(Optional.of(text), Optional.empty()))
                .map(OpenedRecord::whole)
                .orElse(NO_NAME);
    }

    /** What does not open is in the list too, and it hides nothing else. The log says it. */
    public Household all(Tx tx, VaultRef ref, OpenVault open) {
        Optional<VaultContentV1> content = contents.open(tx, ref, open);
        if (content.isEmpty()) {
            SafeLog.warn(LogEvent.VAULT_CONTENT_DAMAGED);
        }
        Map<MethodId, OpenedRecord<UnlockMethodContentV1>> names = labels.all(tx, ref, open);
        List<ListedKey> keys =
                methods.all(tx, ref).stream()
                        .map(key ->
                                new ListedKey(
                                        key.id().value(),
                                        key.kind(),
                                        key.state(),
                                        key.createdAt(),
                                        names.getOrDefault(key.id(), keyOf(key))))
                        .toList();
        return new Household(ref.id().value(), content, keys);
    }
}
