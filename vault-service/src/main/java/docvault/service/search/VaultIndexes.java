package docvault.service.search;

import docvault.service.session.OpenVault;
import docvault.service.session.VaultClosed;
import docvault.service.session.VaultOpened;
import docvault.service.vault.VaultId;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One index for each open vault (docs/spec/05, section 14.1). It lives from the event that the
 * vault is open to the event that its key is overwritten. The same vault opens again only after
 * that.
 */
@Singleton
public class VaultIndexes {

    /** Before all other observers: the fault of one stops those after it. */
    private static final int FIRST = 1;

    /** docs/spec/05, section 14.5. */
    private static final Duration NOT_YET = Duration.ofSeconds(2);

    private final Map<VaultId, VaultIndex> open = new ConcurrentHashMap<>();

    /**
     * The index of this vault, and of no other one. Only a thread in a use of the vault gets it, so
     * its session is checked.
     */
    public VaultIndex of(OpenVault vault) {
        vault.requireUse();
        VaultIndex index = open.values().stream().findFirst().orElse(null);
        if (index == null) {
            // The vault is in the list a moment before its observers know it.
            throw new Refusal(ErrorCode.SERVICE_UNAVAILABLE, NOT_YET);
        }
        return index;
    }

    void opened(@Observes VaultOpened event) {
        open.put(event.vault(), VaultIndex.open());
    }

    void closed(@Observes @Priority(FIRST) VaultClosed event) {
        VaultIndex index = open.remove(event.vault());
        if (index != null) {
            index.drop();
        }
    }
}
