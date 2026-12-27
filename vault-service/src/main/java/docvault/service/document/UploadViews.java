package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.session.OpenVault;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.OpenedRecord;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Reads uploads for the answer to their user. */
@Singleton
class UploadViews {

    private static final UploadFormat UPLOAD = new UploadFormat();

    private final LockedRecords records;
    private final UploadDao uploads;
    private final DocumentDao documents;

    @Inject
    UploadViews(LockedRecords records, UploadDao uploads, DocumentDao documents) {
        this.records = records;
        this.uploads = uploads;
        this.documents = documents;
    }

    /** Empty when the vault has no such upload. */
    Optional<UploadView> find(Tx tx, VaultRef ref, OpenVault open, UploadId id) {
        return uploads.one(tx, ref, id)
                .map(stored -> {
                    DamagedRecords damaged = new DamagedRecords(UPLOAD);
                    OpenedRecord<UploadContentV1> content =
                            damaged.seen(records.look(open, UPLOAD, stored.record()));
                    damaged.report();
                    return UploadView.of(stored, content.orRefuse(), documentsOf(tx, ref, id));
                });
    }

    /**
     * All that are not {@code READ}, the newest first. One that does not open is there too: nobody
     * knows its state, and it hides no other one.
     */
    List<UploadView> unfinished(Tx tx, VaultRef ref, OpenVault open) {
        // First the uploads: one that comes in between is not here. Else it would have no document.
        List<LockedUpload> all = uploads.all(tx, ref);
        Map<UploadId, List<UUID>> ids = documents.idsByUpload(tx, ref);
        DamagedRecords damaged = new DamagedRecords(UPLOAD);
        List<UploadView> views = new ArrayList<>();
        for (LockedUpload stored : all) {
            List<UUID> ofUpload = ids.getOrDefault(new UploadId(stored.record().id()), List.of());
            OpenedRecord<UploadContentV1> opened =
                    damaged.seen(records.look(open, UPLOAD, stored.record()));
            Optional<UploadContentV1> content = opened.content();
            if (content.isEmpty()) {
                views.add(UploadView.unopened(stored, opened, ofUpload));
            } else if (content.get().readingState() != ReadingState.READ) {
                views.add(UploadView.of(stored, content.get(), ofUpload));
            }
        }
        damaged.report();
        return views;
    }

    private List<UUID> documentsOf(Tx tx, VaultRef ref, UploadId id) {
        return documents.ofUpload(tx, ref, id).stream()
                .map(document -> document.record().id())
                .toList();
    }
}
