package docvault.service.storage;

/** What a stored file is, and the table of the record that names it (docs/spec/README.md, 9.9). */
public enum ObjectKind {
    UPLOAD_FILE("upload"),
    PAGE_TEXT("page_set"),
    PAGE_IMAGE("page_set"),
    INDEX_FILE("index_snapshot"),
    RESULT("job"),
    RESULT_PART("job");

    private final String ownerType;

    ObjectKind(String ownerType) {
        this.ownerType = ownerType;
    }

    /** The table without its schema. */
    public String ownerType() {
        return ownerType;
    }
}
