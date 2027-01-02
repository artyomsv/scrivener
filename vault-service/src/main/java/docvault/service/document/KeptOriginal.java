package docvault.service.document;

import docvault.service.storage.KeptFile;
import java.util.Locale;
import java.util.Optional;

/** What the vault has of one upload when a part of an export starts (docs/spec/05, 18.1). */
public sealed interface KeptOriginal {

    /**
     * It can be given, and its data key is open.
     *
     * @param bytes the size of the original, from the record of its upload
     */
    // holds content
    record Whole(String name, long bytes, KeptFile file) implements KeptOriginal {
        @Override
        public String toString() {
            return "Whole[]";
        }
    }

    /**
     * It is not given.
     *
     * @param name empty when the record does not say it
     */
    // holds content
    record Missing(Optional<String> name, Reason reason) implements KeptOriginal {
        @Override
        public String toString() {
            return "Missing[]";
        }
    }

    /** Why an export does not have an original. The person reads it in the export. */
    enum Reason {
        DELETED,
        VIRUS_FOUND,
        RECORD_CONTENT_DAMAGED,
        OLD_KEY_MISSING,

        /** The file is lost, somebody changed it, or its data key does not open. */
        FILE_DAMAGED,

        /** The file is still on its way. The plan never has it. */
        NOT_COMPLETE,

        /** The upload came after the plan. */
        AFTER_PLAN;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }
}
