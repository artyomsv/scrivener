package docvault.service.document;

import docvault.service.content.ContentRefusedException;
import docvault.service.db.Tx;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.MarkMoves.Paper;
import docvault.service.document.MarkMoves.Rank;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.CopyMarkDao;
import docvault.service.document.dao.DocumentDao;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.session.OpenVault;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.NewVersion;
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
 * Moves the marks of the copies before their first paper goes (docs/spec/05, sections 11.3 and
 * 19.2). The caller holds the row of the vault, so no other mark comes meanwhile.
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
    private final LockedRecords records;

    @Inject
    CopyMarks(CopyMarkDao dao, DocumentDao documents, LockedRecords records) {
        this.dao = dao;
        this.documents = documents;
        this.records = records;
    }

    /** The records that do not open. Their marks stay as they are. */
    private static final class Damage {
        private long count;
    }

    /**
     * @param gone the documents that the caller deletes after this, in the same transaction
     */
    void move(Tx tx, VaultRef ref, OpenVault open, Set<DocumentId> gone) {
        if (gone.isEmpty()) {
            return;
        }
        Damage damage = new Damage();
        MarkMoves marks = new MarkMoves(papers(tx, ref, open, gone, damage), gone);
        marks.moves(ranks(tx, ref, open, marks.uploads(), damage))
                .forEach((id, mark) -> write(tx, ref, open, id, mark));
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
        List<LockedDocument> part;
        do {
            part = dao.documentsAfter(tx, ref, last, PART);
            for (LockedDocument document : part) {
                last = new DocumentId(document.record().id());
                Optional<DocumentContentV1> content = ifItOpens(() -> open(open, document));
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
            Tx tx, VaultRef ref, OpenVault open, Set<UploadId> uploads, Damage damage) {
        Map<UploadId, Rank> ranks = new HashMap<>();
        for (LockedUpload upload : dao.uploads(tx, ref, List.copyOf(uploads))) {
            Optional<UploadContentV1> content =
                    ifItOpens(() -> records.open(open, UPLOAD, upload.record()));
            if (content.isEmpty()) {
                damage.count++;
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

    private DocumentContentV1 open(OpenVault open, LockedDocument document) {
        return records.openBelow(open, DOCUMENT, document.record(), document.uploadId().value());
    }

    /**
     * Empty when it is damaged, when somebody moved it to another row, or when a newer build wrote
     * it.
     */
    private static <T> Optional<T> ifItOpens(Supplier<T> record) {
        try {
            return Optional.of(record.get());
        } catch (Refusal e) {
            if (e.code() != ErrorCode.INTERNAL_ERROR || e.getCause() != null) {
                throw e;
            }
            return Optional.empty();
        } catch (ContentRefusedException e) {
            return Optional.empty();
        }
    }

    private void write(
            Tx tx, VaultRef ref, OpenVault open, DocumentId id, Optional<Duplicate> mark) {
        LockedDocument document = documents.one(tx, ref, id).orElseThrow();
        int version = document.record().version();
        DocumentContentV1 content = open(open, document).withDuplicate(mark);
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
