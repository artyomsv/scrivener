package docvault.service.document;

import docvault.pack.api.ValueState;
import docvault.service.db.Tx;
import docvault.service.document.DocumentContentV1.Attribute;
import docvault.service.document.DocumentContentV1.Difference;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.DocumentContentV1.Duplicate.Decision;
import docvault.service.document.DocumentContentV1.Duplicate.Kind;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.ListedPapers.ListedUpload;
import docvault.service.document.ListedPapers.Papers;
import docvault.service.document.dao.UploadDao;
import docvault.service.session.OpenVault;
import docvault.service.storage.MemoryStore;
import docvault.service.vault.TestKeys;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Uploads and documents for the tables of an export. */
public final class ExportedRows {

    public static final String NAME = "CANARY-document-name";
    public static final String ISSUER = "CANARY-issuer";
    public static final String ON_PAPER = "CANARY-person-text";

    private ExportedRows() {}

    /**
     * A stored upload with two documents. The second one is read, and its properties have all
     * states. Gives the ID of this one.
     */
    public static Ids addRead(Tx tx, MemoryStore store, String type, UUID person) {
        Attribute<Integer> year =
                new Attribute<>(
                        Optional.of(1970),
                        ValueState.CHECKED,
                        Optional.empty(),
                        Optional.of(new Difference<>(1971, Optional.empty())));
        UUID upload = DocumentRows.addWithFile(tx, store).upload();
        DocumentContentV1 content =
                new DocumentContentV1(
                        upload,
                        Optional.of(1),
                        Optional.of(2),
                        NAME,
                        false,
                        Optional.of(attribute(type, ValueState.CHECKED)),
                        Optional.of(year),
                        Optional.of(attribute(person, ValueState.MACHINE)),
                        Optional.of(attribute(ISSUER, ValueState.UNCLEAR)),
                        Optional.of(ON_PAPER),
                        Optional.of(attribute(LocalDate.EPOCH, ValueState.MACHINE)),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty());
        return new Ids(upload, DocumentRows.addDocument(tx, upload, content));
    }

    /** One more document of this upload, with this name and no property. */
    public static UUID addNamed(Tx tx, UUID upload, String name) {
        return DocumentRows.addDocument(tx, upload, DocumentRows.wholeFile(upload, name));
    }

    /** One more document of this upload for a person. A later reading found another one. */
    public static UUID addOfPerson(Tx tx, UUID upload, UUID person, UUID newer) {
        DocumentContentV1 content =
                new DocumentContentV1(
                        upload,
                        Optional.empty(),
                        Optional.empty(),
                        NAME,
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(
                                new Attribute<>(
                                        Optional.of(person),
                                        ValueState.CHECKED,
                                        Optional.empty(),
                                        Optional.of(new Difference<>(newer, Optional.empty())))),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty());
        return add(tx, content);
    }

    /** A document that the app took for the same paper as another one. */
    public static UUID addCopy(Tx tx, UUID upload, UUID first, Optional<Decision> decision) {
        Duplicate mark =
                new Duplicate(
                        Kind.SAME_PAPER, first, decision, decision.map(answer -> Instant.EPOCH));
        return add(
                tx, DocumentRows.wholeFile(upload, "TEST-copy").withDuplicate(Optional.of(mark)));
    }

    public static UUID add(Tx tx, DocumentContentV1 content) {
        return DocumentRows.addDocument(tx, content.uploadId(), content);
    }

    /** Without a document and without a file in S3. */
    public static UUID addUpload(Tx tx, UploadContentV1 content) {
        VaultRef vault = TestVaults.mine(tx);
        UUID id = UUID.randomUUID();
        byte[] locked = TestKeys.lockNew(tx, vault, new UploadFormat(), id, content);
        new UploadDao().add(tx, vault, new UploadId(id), locked);
        return id;
    }

    private static <T> Attribute<T> attribute(T value, ValueState state) {
        return new Attribute<>(Optional.of(value), state, Optional.empty(), Optional.empty());
    }

    /**
     * The lists, when somebody deletes this upload just before the service asks for them.
     *
     * @param real the service itself and not its proxy
     */
    public static ListedPapers without(ListedPapers real, UUID upload) {
        return new ListedPapers(null, null, null) {
            @Override
            public Papers all(Tx tx, VaultRef ref, OpenVault open) {
                Papers all = real.all(tx, ref, open);
                return new Papers(
                        all.uploads().stream()
                                .filter(one -> !one.id().value().equals(upload))
                                .toList(),
                        all.documents().stream()
                                .filter(one -> !upload.equals(one.uploadId()))
                                .toList(),
                        all.marks());
            }
        };
    }

    /** A vault with so many documents that the browser does not take their table at once. */
    public static ListedPapers many(UUID upload, int count, int nameLength) {
        DocumentView one =
                new DocumentView(
                        UUID.randomUUID(),
                        upload,
                        1,
                        null,
                        null,
                        "a".repeat(nameLength),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        false,
                        Instant.EPOCH,
                        null,
                        null);
        Papers papers =
                new Papers(
                        List.of(
                                new ListedUpload(
                                        new UploadId(upload),
                                        Optional.of("TEST-letter.pdf"),
                                        Optional.empty())),
                        Collections.nCopies(count, one),
                        List.of());
        return new ListedPapers(null, null, null) {
            @Override
            public Papers all(Tx tx, VaultRef ref, OpenVault open) {
                return papers;
            }
        };
    }
}
