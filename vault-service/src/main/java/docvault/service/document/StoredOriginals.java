package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.UploadDao;
import docvault.service.session.OpenVault;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.List;

/** Which originals an export can give (docs/spec/05, section 18.1). It opens no file. */
@Singleton
public class StoredOriginals {

    /**
     * The original of one upload, without its name.
     *
     * @param bytes the size before the padding
     */
    public record StoredOriginal(UploadId upload, int version, long bytes) {

        @Override
        public String toString() {
            return "StoredOriginal[]";
        }
    }

    private static final UploadFormat UPLOAD = new UploadFormat();

    private final LockedRecords records;
    private final UploadDao uploads;

    @Inject
    StoredOriginals(LockedRecords records, UploadDao uploads) {
        this.records = records;
        this.uploads = uploads;
    }

    /**
     * The oldest first. An upload without a complete file is not here, and neither is a blocked
     * one. One that does not open stops nothing: nobody knows its file, and only the log counts it.
     */
    public List<StoredOriginal> all(Tx tx, VaultRef ref, OpenVault open) {
        DamagedRecords damaged = new DamagedRecords(UPLOAD);
        List<StoredOriginal> originals = new ArrayList<>();
        for (LockedUpload stored : uploads.all(tx, ref).reversed()) {
            damaged.seen(records.look(open, UPLOAD, stored.record()))
                    .content()
                    .filter(StoredOriginals::isGiven)
                    .map(upload -> original(stored, upload))
                    .ifPresent(originals::add);
        }
        damaged.report();
        return originals;
    }

    private static boolean isGiven(UploadContentV1 upload) {
        return upload.objectId().isPresent()
                && upload.readingState() != ReadingState.BLOCKED
                && upload.readingState() != ReadingState.READING
                && upload.readingState() != ReadingState.SPLIT_REVIEW;
    }

    private static StoredOriginal original(LockedUpload stored, UploadContentV1 upload) {
        return new StoredOriginal(
                new UploadId(stored.record().id()), stored.record().version(), upload.trueBytes());
    }
}
