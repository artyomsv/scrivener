package docvault.service.export;

import docvault.service.document.DocumentContentV1.Duplicate.Decision;
import docvault.service.vault.MethodKind;
import docvault.service.vault.MethodState;
import docvault.service.vault.VaultContentV1.Role;

/**
 * What a row of data/vault.csv is about, in both languages (docs/spec/05, section 18.2). The words
 * are here, because nobody finds them on a page when the app is gone.
 */
record VaultWords(String german, String english) {

    static final VaultWords VAULT = new VaultWords("Tresor", "Vault");
    static final VaultWords VAULT_NAME = new VaultWords("Tresor: Name", "Vault: name");
    static final VaultWords VAULT_PLACE = new VaultWords("Tresor: Ort", "Vault: place");
    static final VaultWords PERSON = new VaultWords("Person", "Person");
    static final VaultWords BIRTH_YEAR =
            new VaultWords("Person: Geburtsjahr", "Person: year of birth");
    static final VaultWords YEAR = new VaultWords("Jahr", "Year");
    static final VaultWords NOT_NEEDED =
            new VaultWords("Jahr: als nicht nötig markiert", "Year: marked as not needed");

    static VaultWords of(Role role) {
        return switch (role) {
            case PRIMARY -> new VaultWords("Person: Person 1", "Person: person 1");
            case PARTNER -> new VaultWords("Person: Partnerin oder Partner", "Person: partner");
            case CHILD -> new VaultWords("Person: Kind", "Person: child");
            case OTHER -> new VaultWords("Person: andere Person", "Person: other person");
        };
    }

    static VaultWords of(MethodKind kind, MethodState state) {
        VaultWords words =
                switch (kind) {
                    case VAULT_CODE -> new VaultWords("Schlüssel: Tresorcode", "Key: vault code");
                    case RECOVERY_KEY ->
                            new VaultWords(
                                    "Schlüssel: Wiederherstellungsschlüssel", "Key: recovery key");
                };
        return state != MethodState.ENROLLED
                ? words
                : new VaultWords(
                        words.german + ", nicht fertig eingerichtet",
                        words.english + ", not set up to the end");
    }

    /**
     * @param property a column of documents.csv
     */
    static VaultWords ofNewer(String property) {
        VaultWords name =
                switch (property) {
                    case "type" -> new VaultWords("Art", "type");
                    case "year" -> new VaultWords("Jahr", "year");
                    case "person" -> new VaultWords("Person", "person");
                    case "issuer" -> new VaultWords("Aussteller", "issuer");
                    case "document_date" -> new VaultWords("Datum", "date");
                    default -> throw new IllegalArgumentException("no words for this property");
                };
        return new VaultWords("Neuerer Wert: " + name.german, "Newer value: " + name.english);
    }

    /**
     * @param decision null when the person has not decided
     */
    static VaultWords of(Decision decision) {
        return switch (decision) {
            case null ->
                    new VaultWords(
                            "Vielleicht dasselbe Papier, nicht entschieden",
                            "Perhaps the same paper, not decided");
            case SAME ->
                    new VaultWords(
                            "Dasselbe Papier, von Ihnen entschieden",
                            "The same paper, decided by you");
            case DIFFERENT ->
                    new VaultWords(
                            "Nicht dasselbe Papier, von Ihnen entschieden",
                            "Not the same paper, decided by you");
        };
    }
}
