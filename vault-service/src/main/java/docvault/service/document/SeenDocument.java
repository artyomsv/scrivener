package docvault.service.document;

/**
 * What the person saw when they decided to delete a document.
 *
 * @param isLast the dialog said that the scan goes too
 * @param isFrozenConfirmed the person knows that a frozen return uses it
 */
record SeenDocument(int version, boolean isLast, boolean isFrozenConfirmed) {

    /** From the texts of the query. A missing one is null. */
    static SeenDocument read(String version, String last, String confirm) {
        SeenQuery query = new SeenQuery();
        SeenDocument seen =
                new SeenDocument(
                        query.number("version", version),
                        query.isTrue("last", last),
                        query.isFrozenConfirmed(confirm));
        query.requireNoFault();
        return seen;
    }
}
