package docvault.service.deletion;

import java.util.List;

/**
 * What the realm gave to the client "docvault-accounts".
 *
 * @param value opens the paths for the administration
 * @param scope the words of the field "scope", with one space between two of them
 */
// holds content
record AccountsToken(String value, String scope) {

    /** Only the whole word counts. Another scope can hold it as a part of its name. */
    boolean hasScope(String word) {
        return List.of(scope.split(" ")).contains(word);
    }

    @Override
    public String toString() {
        return "AccountsToken[" + value.length() + "]";
    }
}
