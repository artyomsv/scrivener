package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.document.KeptOriginal.Missing;
import docvault.service.document.KeptOriginal.Reason;
import docvault.service.document.KeptOriginal.Whole;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.UploadDao;
import docvault.service.session.OpenVault;
import docvault.service.storage.KeptFile;
import docvault.service.storage.KeptFiles;
import docvault.service.storage.ObjectId;
import docvault.service.storage.StoredObjects;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.OpenedRecord;
import docvault.service.vault.dao.VaultRef;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Opens the records and the data keys of some originals, for a work that goes on after a lock of
 * the vault (docs/spec/05, section 18.1). It opens no file.
 */
@ApplicationScoped
public class KeptOriginals {

    private static final UploadFormat UPLOAD = new UploadFormat();

    private final LockedRecords records;
    private final UploadDao uploads;
    private final StoredObjects objects;

    @Inject
    KeptOriginals(LockedRecords records, UploadDao uploads, StoredObjects objects) {
        this.records = records;
        this.uploads = uploads;
        this.objects = objects;
    }

    /**
     * One answer for each of these uploads, in this order.
     *
     * @param keys gets the data keys. The caller closes it, also when this fails
     */
    public List<KeptOriginal> keep(
            Tx tx, VaultRef ref, OpenVault open, List<UploadId> ids, KeptFiles keys) {
        DamagedRecords damaged = new DamagedRecords(UPLOAD);
        Map<UUID, OpenedRecord<UploadContentV1>> found = new HashMap<>();
        for (LockedUpload stored : uploads.some(tx, ref, ids)) {
            found.put(
                    stored.record().id(),
                    damaged.seen(records.look(open, UPLOAD, stored.record())));
        }
        damaged.report();
        List<ObjectId> files =
                found.values().stream()
                        .flatMap(record -> record.content().stream())
                        .filter(upload -> upload.readingState() != ReadingState.BLOCKED)
                        .flatMap(KeptOriginals::fileOf)
                        .toList();
        objects.keep(tx, ref, open, files, keys);
        return ids.stream()
                .map(id -> original(tx, ref, id, Optional.ofNullable(found.get(id.value())), keys))
                .toList();
    }

    private KeptOriginal original(
            Tx tx,
            VaultRef ref,
            UploadId id,
            Optional<OpenedRecord<UploadContentV1>> found,
            KeptFiles keys) {
        if (found.isEmpty()) {
            return deleted();
        }
        Optional<UploadContentV1> content = found.get().content();
        if (content.isEmpty()) {
            boolean isDamaged = found.get().isDamaged();
            return new Missing(
                    Optional.empty(),
                    isDamaged ? Reason.RECORD_CONTENT_DAMAGED : Reason.OLD_KEY_MISSING);
        }
        UploadContentV1 upload = content.get();
        Optional<String> name = Optional.of(upload.name());
        if (upload.readingState() == ReadingState.BLOCKED) {
            return new Missing(name, Reason.VIRUS_FOUND);
        }
        Optional<KeptFile> file = fileOf(upload).findFirst().flatMap(keys::of);
        if (file.isPresent()) {
            return new Whole(upload.name(), upload.trueBytes(), file.get());
        }
        // A deletion can come between the two questions to the database.
        boolean isThere = uploads.one(tx, ref, id).isPresent();
        return isThere ? new Missing(name, Reason.FILE_DAMAGED) : deleted();
    }

    private static Stream<ObjectId> fileOf(UploadContentV1 upload) {
        return upload.objectId().stream().map(ObjectId::new);
    }

    private static KeptOriginal deleted() {
        return new Missing(Optional.empty(), Reason.DELETED);
    }
}
