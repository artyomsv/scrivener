package docvault.service.document;

import docvault.service.account.CurrentUser;
import docvault.service.db.Tx;
import docvault.service.deletion.DeletionTarget;
import docvault.service.deletion.Deletions;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.UploadDao;
import docvault.service.session.OpenVault;
import docvault.service.session.RequestVault;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import docvault.service.web.SteadyClock;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Takes the content of an announced upload (docs/spec/05, section 3.4). No transaction is open
 * while the content comes.
 */
@Singleton
class UploadContents {

    /** Of L14. */
    private static final Duration PAUSE = Duration.ofSeconds(5);

    private static final UploadFormat UPLOAD = new UploadFormat();

    private final CurrentUser user;
    private final RequestVault vault;
    private final LockedRecords records;
    private final UploadDao uploads;
    private final RowDeletion rows;
    private final Deletions deletions;
    private final UploadStream stream;
    private final ContentEnd end;
    private final UploadViews views;
    private final SteadyClock clock;
    private final long maxBytes;
    private final UserStreams running;

    @Inject
    UploadContents(
            CurrentUser user,
            RequestVault vault,
            LockedRecords records,
            UploadDao uploads,
            RowDeletion rows,
            Deletions deletions,
            UploadStream stream,
            ContentEnd end,
            UploadViews views,
            SteadyClock clock,
            UploadLimits limits) {
        this.user = user;
        this.vault = vault;
        this.records = records;
        this.uploads = uploads;
        this.rows = rows;
        this.deletions = deletions;
        this.stream = stream;
        this.end = end;
        this.views = views;
        this.clock = clock;
        this.maxBytes = limits.maxBytes();
        this.running = new UserStreams(limits.parallel());
    }

    /**
     * Stores the content and gives the upload as it is then.
     *
     * @param length what the request says, or -1 when it says nothing
     */
    UploadView receive(UploadId id, long length, InputStream body) {
        String sub = user.requireSub();
        if (!running.start(sub)) {
            throw new Refusal(ErrorCode.TOO_MANY_REQUESTS, PAUSE);
        }
        try {
            return store(announced(id, length), body);
        } finally {
            running.end(sub);
        }
    }

    /** All that can be refused before the first byte. */
    private AnnouncedUpload announced(UploadId id, long length) {
        if (length > maxBytes) {
            throw new Refusal(ErrorCode.FILE_TOO_LARGE);
        }
        long bytes =
                vault.with((tx, ref, open) -> {
                    LockedUpload upload =
                            uploads.one(tx, ref, id)
                                    .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
                    UploadContentV1 content = records.open(open, UPLOAD, upload.record());
                    ContentEnd.requireReceiving(content);
                    return content.trueBytes();
                });
        if (length != bytes) {
            throw new Refusal(ErrorCode.SIZE_MISMATCH);
        }
        return new AnnouncedUpload(id, bytes);
    }

    private UploadView store(AnnouncedUpload upload, InputStream body) {
        // The transaction can run twice. The answer comes from the last run.
        AtomicReference<UploadView> answer = new AtomicReference<>();
        try {
            vault.named((vaultId, session) ->
                    stream.store(
                            vaultId,
                            session,
                            upload,
                            new TimedBody(copied(body), clock::nanoTime),
                            (tx, ref, open, file) -> {
                                end.store(tx, ref, open, upload.id(), file);
                                answer.set(views.find(tx, ref, open, upload.id()).orElseThrow());
                            }));
        } catch (Refusal refusal) {
            if (refusal.code() == ErrorCode.FILE_TYPE_REFUSED) {
                deleteRefused(upload.id(), refusal);
            }
            throw refusal;
        }
        return answer.get();
    }

    /** Only for a trial. */
    private static InputStream copied(InputStream body) {
        try {
            Path copy = Files.createTempFile("TEST-", ".copy");
            return new FilterInputStream(body) {
                @Override
                public int read(byte[] target, int offset, int count) throws IOException {
                    int got = super.read(target, offset, count);
                    if (got > 0) {
                        try (OutputStream file =
                                Files.newOutputStream(copy, StandardOpenOption.APPEND)) {
                            file.write(target, offset, got);
                        }
                    }
                    return got;
                }
            };
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** When this does not work, the planned deletion does it later. The first refusal counts. */
    private void deleteRefused(UploadId id, Refusal refusal) {
        try {
            vault.with((tx, ref, open) -> {
                delete(tx, ref, open, id);
                return id;
            });
        } catch (RuntimeException e) {
            refusal.addSuppressed(e);
        }
    }

    /** Another request can have stored the right content in the meantime. That one stays. */
    private void delete(Tx tx, VaultRef ref, OpenVault open, UploadId id) {
        rows.lock(tx, ref, id);
        boolean isReceiving =
                uploads.one(tx, ref, id)
                        .map(upload -> records.open(open, UPLOAD, upload.record()))
                        .filter(content -> content.readingState() == ReadingState.RECEIVING)
                        .isPresent();
        if (isReceiving) {
            rows.delete(tx, ref, id);
            deletions.rowsGo(tx, ref, DeletionTarget.UPLOAD, id.value());
        }
    }
}
