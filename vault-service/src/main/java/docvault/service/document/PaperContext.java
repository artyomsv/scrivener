package docvault.service.document;

/**
 * What a value needs from its paper: the text of the page, the currency of the pack, and the
 * current year.
 */
// holds content
public record PaperContext(String pageText, String packCurrency, int currentYear) {

    @Override
    public String toString() {
        return "PaperContext[" + pageText.length() + "]";
    }
}
