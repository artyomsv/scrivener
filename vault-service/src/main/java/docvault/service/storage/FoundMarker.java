package docvault.service.storage;

import java.util.Locale;
import java.util.Optional;

/** What a bucket answered to the question for its marker. A fault of S3 is no answer. */
record FoundMarker(boolean isThere, Optional<BucketMarker> marker) {

    static final FoundMarker NOTHING = new FoundMarker(false, Optional.empty());

    enum Answer {
        OURS,
        MISSING,

        /** Of another installation, or of our other bucket. */
        FOREIGN,
        UNREADABLE;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    static FoundMarker of(byte[] text) {
        return new FoundMarker(true, BucketMarker.parse(text));
    }

    Answer to(BucketMarker expected) {
        if (!isThere) {
            return Answer.MISSING;
        }
        if (marker.isEmpty()) {
            return Answer.UNREADABLE;
        }
        return expected.role() == BucketRole.VAULT || expected.role() == BucketRole.CONTROL
                ? Answer.OURS
                : Answer.FOREIGN;
    }
}
