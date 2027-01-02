package docvault.service.log;

import java.util.UUID;

/** A random ID that tells nothing without the database. */
public record IdField(Name name, UUID id) implements Field {

    /** There is no name for a user, a vault or a document. */
    public enum Name {
        REQUEST_ID("requestId"),
        JOB_ID("jobId"),
        RUNNER_ID("runnerId"),

        /** An unlock method. */
        METHOD_ID("methodId"),

        /** A year of a vault. */
        PERIOD_ID("periodId"),

        /** A row of vault.data_key. */
        DATA_KEY_ID("dataKeyId"),

        /** The ID in our database, and the one in the marker of a bucket. */
        INSTALLATION_ID("installationId"),
        MARKER_ID("markerId"),

        /** A file of the delete list. Only a command that a person starts writes it. */
        ENTRY_ID("entryId");

        private final String key;

        Name(String key) {
            this.key = key;
        }
    }

    @Override
    public String key() {
        return name.key;
    }

    @Override
    public String value() {
        return id.toString();
    }
}
