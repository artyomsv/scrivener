package docvault.service.document;

import docvault.service.content.ContentRefusedException;
import docvault.service.db.Tx;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.MarkMoves.Paper;
import docvault.service.document.MarkMoves.Rank;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.CopyMarkDao;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.session.OpenVault;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.NewVersion;
import docvault.service.vault.OpenedRecord;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Moves the marks of the copies before their first paper can not count any more (docs/spec/05,
 * sections 11.3 and 19.2). The caller holds the row of the vault, so no other mark comes meanwhile.
 */
@Singleton
class CopyMarks {

    /** The most documents of one question. Their closed content is not in memory all at once. */
    static final int PART = 500;

    private static final DocumentFormat DOCUMENT = new DocumentFormat();
    private static final UploadFormat UPLOAD = new UploadFormat();
    private static final DocumentId BEFORE_ALL = new DocumentId(new UUID(0, 0));

    private final CopyMarkDao dao;
    private final DocumentDao documents;
    private final UploadDao uploads;
    private final LockedRecords records;

    @Inject
    CopyMarks(CopyMarkDao dao, DocumentDao documents, UploadDao uploads, LockedRecords records) {
        this.dao = dao;
        this.documents = documents;
        this.uploads = uploads;
        this.records = records;
    }

    /**
     * The records that do not open. Such a document keeps its mark. A copy whose upload does not
     * open can not take the place, and its mark moves like the others.
     */
    private static final class Damage {
        private long count;
    }

    /**
     * The one way for the marks to leave a paper. A deletion calls it before its rows go. A change
     * that sets an upload to BLOCKED calls it with the documents of this upload, because a blocked
     * paper can not count either.
     *
     * @param gone the documents that can not count after this transaction
     */
    void moveFrom(Tx tx, VaultRef ref, OpenVault open, Set<DocumentId> gone) {
        if (gone.isEmpty()) {
            return;
        }
        Damage damage = new Damage();
        MarkMoves marks = new MarkMoves(papers(tx, ref, open, gone, damage), gone);
        Map<DocumentId, Optional<Duplicate>> moves =
                marks.moves(ranks(tx, ref, open, marks.uploads(), damage));
        // Rule R4: the rows of all records, and only then the first data key.
        List<DocumentId> held = dao.hold(tx, ref, List.copyOf(moves.keySet()));
        for (int from = 0; from < held.size(); from += PART) {
            List<DocumentId> part = held.subList(from, Math.min(from + PART, held.size()));
            for (LockedPaper document : dao.some(tx, ref, part)) {
                write(tx, ref, open, document, moves.get(new DocumentId(document.record().id())));
            }
        }
        if (damage.count > 0) {
            SafeLog.warn(
                    LogEvent.DOCUMENT_MARKS_NOT_READ,
                    new NumberField(NumberField.Name.COUNT, damage.count));
        }
    }

    private List<Paper> papers(
            Tx tx, VaultRef ref, OpenVault open, Set<DocumentId> gone, Damage damage) {
        List<Paper> papers = new ArrayList<>();
        DocumentId last = BEFORE_ALL;
        List<LockedPaper> part;
        do {
            part = dao.after(tx, ref, last, PART);
            for (LockedPaper document : part) {
                last = new DocumentId(document.record().id());
                Optional<DocumentContentV1> content = ifItOpens(() -> look(open, document));
                if (content.isEmpty() && !gone.contains(last)) {
                    damage.count++;
                }
                papers.add(
                        new Paper(
                                last,
                                document.uploadId(),
                                content.flatMap(DocumentContentV1::duplicate)));
            }
        } while (part.size() == PART);
        return papers;
    }

    private Map<UploadId, Rank> ranks(
            Tx tx, VaultRef ref, OpenVault open, Set<UploadId> wanted, Damage damage) {
        Map<UploadId, Rank> ranks = new HashMap<>();
        for (LockedUpload upload : uploads.some(tx, ref, List.copyOf(wanted))) {
            // Planted fault H: an upload without its data key stops the deletion.
            if (upload.record().lockedKey() == null) {
                throw new Refusal(ErrorCode.INTERNAL_ERROR);
            }
            Optional<UploadContentV1> content =
                    ifItOpens(() -> records.look(open, UPLOAD, upload.record()));
            // Planted fault F: an upload that does not open is not counted.
            // Planted fault G: it gets the rank of an unread upload.
            if (content.isEmpty()) {
                damage.count += 0;
                ranks.put(
                        new UploadId(upload.record().id()), new Rank(false, upload.createdAt()));
            }
            content.map(UploadContentV1::readingState)
                    .filter(state -> state != ReadingState.BLOCKED)
                    .ifPresent(state ->
                            ranks.put(
                                    new UploadId(upload.record().id()),
                                    new Rank(state == ReadingState.READ, upload.createdAt())));
        }
        return ranks;
    }

    private OpenedRecord<DocumentContentV1> look(OpenVault open, LockedPaper document) {
        return records.lookBelow(open, DOCUMENT, document.record(), document.uploadId().value());
    }

    /**
     * Empty when it is damaged, when its old key is gone, or when somebody moved it to another row.
     * Also when a newer build wrote it: a list stops there, but a deletion must go on.
     */
    private static <T> Optional<T> ifItOpens(Supplier<OpenedRecord<T>> record) {
        try {
            return record.get().content();
        } catch (Refusal e) {
            if (e.code() != ErrorCode.INTERNAL_ERROR) {
                throw e;
            }
            return Optional.empty();
        } catch (ContentRefusedException e) {
            return Optional.empty();
        }
    }

    private void write(
            Tx tx, VaultRef ref, OpenVault open, LockedPaper document, Optional<Duplicate> mark) {
        DocumentId id = new DocumentId(document.record().id());
        int version = document.record().version();
        DocumentContentV1 content = look(open, document).orRefuse().withDuplicate(mark);
        records.write(
                tx,
                ref,
                open,
                new NewVersion<>(DOCUMENT, id.value(), version + 1, content),
                locked -> {
                    documents.update(tx, ref, id, version, locked);
                    return true;
                });
    }
}
