package docvault.pack.api;

import java.util.List;

/** Name and version of a pack. */
public record PackInfo(
        String id,
        String version,
        String nameKey,
        String currency,
        List<String> documentLanguages,
        List<String> jurisdictions) {

    public PackInfo {
        Rules.text(id, "id");
        Rules.text(version, "version");
        Rules.text(nameKey, "nameKey");
        Rules.text(currency, "currency");
        documentLanguages = Rules.texts(documentLanguages, "documentLanguages");
        jurisdictions = Rules.texts(jurisdictions, "jurisdictions");
    }
}
