package docvault.service.log;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The ID of an AI provider, as the table vault.consent wants it. Its form leaves no room for an
 * address or a sentence.
 */
public record ProviderId(String text) {

    private static final Pattern FORM = Pattern.compile("[a-z0-9-]{1,40}");

    public ProviderId {
        if (!FORM.matcher(text).matches()) {
            throw new IllegalArgumentException("Not the form of a provider ID");
        }
    }

    /** Empty for a text of another form. */
    public static Optional<ProviderId> of(String text) {
        return FORM.matcher(text).matches() ? Optional.of(new ProviderId(text)) : Optional.empty();
    }
}
