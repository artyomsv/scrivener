package docvault.service.document;

import docvault.crypto.PaddingFrame;
import docvault.service.db.Tx;
import docvault.service.storage.OriginalFiles;
import docvault.service.storage.WaitingFile;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;

/**
 * L15 before the first byte of a content (docs/spec/05, section 3.2). Files of failed tries take
 * space in S3 too. If they did not count here, one user could fill the storage with them.
 */
@Singleton
class UploadRoom {

    /** The purge looks each minute, and it needs some time for its work. */
    static final Duration CLEAN_UP = Duration.ofMinutes(2);

    private final OriginalFiles files;
    private final UploadLimits limits;

    @Inject
    UploadRoom(OriginalFiles files, UploadLimits limits) {
        this.files = files;
        this.limits = limits;
    }

    /**
     * It takes no lock: streams of the same moment do not see each other, and L14 limits them. The
     * last transaction checks the complete files again.
     */
    void require(Tx tx, VaultRef ref, long newBytes) {
        long over =
                files.paddedBytes(tx, ref)
                        + PaddingFrame.sizeFor(newBytes)
                        - limits.maxVaultBytes();
        if (over > 0) {
            throw new Refusal(ErrorCode.VAULT_FULL);
        }
        List<WaitingFile> waiting = files.neverComplete(tx, ref, limits.unfinished());
        over += waiting.stream().mapToLong(WaitingFile::paddedBytes).sum();
        if (over > 0) {
            throw new Refusal(ErrorCode.TOO_MANY_REQUESTS, untilSoMuchIsFree(over, waiting));
        }
    }

    /** All these files together free enough, because the complete ones leave room. */
    private static Duration untilSoMuchIsFree(long bytes, List<WaitingFile> waiting) {
        long missing = bytes;
        Duration left = Duration.ZERO;
        for (WaitingFile file : waiting) {
            if (missing > 0) {
                missing -= file.paddedBytes();
                left = waiting.getFirst().left();
            }
        }
        return left.plus(CLEAN_UP);
    }
}
