package docvault.service.log;

/**
 * A constant of an enum, written as its toString(). An enum whose codes are no Java names, for
 * example the templates of the routes, gives the code there.
 */
public record CodeField(Name name, Enum<?> code) implements Field {

    public enum Name {
        ROUTE("route"),
        METHOD("method"),
        JOB_TYPE("jobType"),
        JOB_STATE("jobState"),
        FAILURE_CODE("failureCode"),

        /** A part of a longer work. */
        STEP("step"),

        /** The role of a bucket, not its name. */
        BUCKET("bucket"),
        MARKER("marker"),

        /** The role in the marker. It is another one when two buckets changed places. */
        MARKER_BUCKET("markerBucket"),

        /** The kind of a file that was written for another bucket. */
        OTHER_FILES("otherFiles"),

        /** What an entry of the delete list deletes. */
        TARGET_TYPE("targetType");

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
        return code.toString();
    }
}
