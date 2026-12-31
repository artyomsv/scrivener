package docvault.service.document;

/**
 * What the person saw when they decided to delete an upload.
 *
 * @param documents how many documents the dialog named
 * @param isFrozenConfirmed the person knows that a frozen return uses one of them
 */
record SeenUpload(int version, int documents, boolean isFrozenConfirmed) {

    /** From the texts of the query. A missing one is null. */
    static SeenUpload read(String version, String documents, String confirm) {
        SeenQuery query = new SeenQuery();
        SeenUpload seen =
                new SeenUpload(
                        query.number("version", version),
                        query.number("documents", documents),
                        query.isFrozenConfirmed(confirm));
        query.requireNoFault();
        return seen;
    }
}
