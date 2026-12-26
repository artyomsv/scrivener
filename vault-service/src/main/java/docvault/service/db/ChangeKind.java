package docvault.service.db;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/** What kind of record changed (docs/spec/README.md, section 12). */
public enum ChangeKind {
    VAULT(Versions.COUNTED),
    UNLOCK_METHOD(Versions.NONE),
    VAULT_SESSION(Versions.NONE),
    KEY_CHANGE(Versions.NONE),
    UPLOAD(Versions.COUNTED),
    DOCUMENT(Versions.COUNTED),
    VALUE_SET(Versions.COUNTED),
    SPLIT_PLAN(Versions.COUNTED),
    JOB(Versions.NONE),
    AGENT_RUN(Versions.COUNTED),
    PROPOSAL(Versions.COUNTED),
    OPEN_QUESTION(Versions.COUNTED),
    PERIOD(Versions.COUNTED),
    FILING(Versions.COUNTED),
    FROZEN_FILING(Versions.NONE),
    CONSENT(Versions.NONE),
    AI_USE(Versions.NONE),
    ACCOUNT(Versions.NONE);

    /** Whether the user sees a version of such a record (docs/spec/03, section 12.1). */
    private enum Versions {
        COUNTED,
        NONE
    }

    private final Versions versions;

    ChangeKind(Versions versions) {
        this.versions = versions;
    }

    boolean hasVersion() {
        return versions == Versions.COUNTED;
    }

    /** The name in our answers, for example "vault_session". */
    @JsonValue
    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }
}
