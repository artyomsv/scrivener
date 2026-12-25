package docvault.service.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Locale;

/** The languages of the UI. */
public enum Language {
    @JsonProperty("de")
    DE,
    @JsonProperty("en")
    EN;

    /** The code as it is in the database, for example "de". */
    public static Language of(String code) {
        return valueOf(code.toUpperCase(Locale.ROOT));
    }
}
