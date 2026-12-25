package docvault.service.account;

import com.fasterxml.jackson.annotation.JsonValue;

/** The roles of people in Keycloak. It has others, for example the one of the runner. */
public enum Role {
    CORPUS_EDITOR("corpus-editor"),
    OPERATOR("operator");

    private final String keycloakName;

    Role(String keycloakName) {
        this.keycloakName = keycloakName;
    }

    /** The name in the token, and in our answers. */
    @JsonValue
    public String keycloakName() {
        return keycloakName;
    }
}
