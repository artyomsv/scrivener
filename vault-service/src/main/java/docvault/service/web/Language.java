package docvault.service.web;

import com.fasterxml.jackson.annotation.JsonProperty;

/** The languages of the UI. */
public enum Language {
    @JsonProperty("de")
    DE,
    @JsonProperty("en")
    EN
}
