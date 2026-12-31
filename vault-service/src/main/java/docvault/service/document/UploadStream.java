package docvault.service.document;

import docvault.service.session.SessionName;
import docvault.service.storage.NewObject;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectKind;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.StoredObjects;
import docvault.service.vault.VaultId;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.InputStream;

/**
 * Takes the content of an upload while it comes in (docs/spec/05, section 3.4): it checks the first
 * bytes and the size, makes the hash, and gives the content to {@link StoredObjects}, which locks
 * and stores it. No readable byte goes to a disk, and never the whole file is in memory.
 */
@Singleton
public final class UploadStream {

    private final StoredObjects files;

    @Inject
    public UploadStream(StoredObjects files) {
        this.files = files;
    }

    /**
     * Stores the content of one upload. The caller has checked the session, the state of the upload
     * and the limits, and is in no transaction.
     *
     * <p>It throws a {@link docvault.service.web.Refusal} with one of these codes. {@code
     * file_type_refused}: no row was written and nothing was sent to S3. {@code size_mismatch}: the
     * body broke or has another size, and the upload can be sent again. {@code vault_locked} and
     * {@code service_unavailable}: from {@link StoredObjects}. When the storage is closed, no byte
     * of the body was read. In each case, no file stays that could be opened.
     *
     * @param body is read once, max one byte more than announced, and stays open. Its IOException
     *     means that the browser stopped
     * @param end writes the records of the upload
     */
    public StoredUpload store(
            VaultId vault,
            SessionName session,
            AnnouncedUpload upload,
            InputStream body,
            UploadEnd end) {
        files.requireStore();
        IncomingFile file =
                IncomingFile.start(
                        docvault.service.storage.TrialFault.isOn("upload")
                                ? docvault.service.storage.TrialFault.kept(body)
                                : body,
                        upload.bytes());
        try {
            ObjectId id =
                    files.write(
                            vault,
                            session,
                            new NewObject(
                                    ObjectKind.UPLOAD_FILE, upload.id().value(), upload.bytes()),
                            file.content(),
                            (tx, ref, open, stored) -> end.in(tx, ref, open, file.stored(stored)));
            return file.stored(id);
        } catch (ObjectStoreException e) {
            // Each fault of the storage itself is already a refusal.
            throw IncomingFile.wrongSize(e);
        }
    }
}
