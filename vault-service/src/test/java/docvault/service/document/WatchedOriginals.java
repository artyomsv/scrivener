package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.document.KeptOriginal.Whole;
import docvault.service.session.OpenVault;
import docvault.service.storage.KeptFile;
import docvault.service.storage.KeptFiles;
import docvault.service.vault.dao.VaultRef;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Shows what becomes of the data keys that {@link KeptOriginals} opens. */
public final class WatchedOriginals extends KeptOriginals {

    private final KeptOriginals real;
    private final List<KeptFile> files = new ArrayList<>();

    /**
     * @param real the service itself and not its proxy
     */
    public WatchedOriginals(KeptOriginals real) {
        super(null, null, null);
        this.real = real;
    }

    @Override
    public synchronized List<KeptOriginal> keep(
            Tx tx, VaultRef ref, OpenVault open, List<UploadId> ids, KeptFiles keys) {
        List<KeptOriginal> kept = real.keep(tx, ref, open, ids, keys);
        kept.stream()
                .filter(Whole.class::isInstance)
                .map(one -> ((Whole) one).file())
                .distinct()
                .forEach(files::add);
        return kept;
    }

    /** All that were opened until now. */
    public synchronized int all() {
        return files.size();
    }

    /** Those whose key still opens the file. */
    public synchronized long usable() {
        return files.stream().filter(WatchedOriginals::opens).count();
    }

    private static boolean opens(KeptFile file) {
        try (InputStream content = file.open()) {
            return content.read() != -1;
        } catch (IllegalStateException e) {
            return false;
        } catch (Exception e) {
            throw new AssertionError("another fault than a closed key", e);
        }
    }
}
