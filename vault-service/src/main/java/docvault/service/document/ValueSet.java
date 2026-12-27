package docvault.service.document;

/**
 * One version of the values of a document, open.
 *
 * @param version a writer sends the next one
 */
// holds content
public record ValueSet(int version, ValueSetContentV1 content) {

    @Override
    public String toString() {
        return "ValueSet[]";
    }
}
