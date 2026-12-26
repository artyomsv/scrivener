package docvault.service.storage;

import java.util.Locale;
import java.util.Optional;

/** What a bucket answered to the question for its marker. A fault of S3 is no answer. */
record FoundMarker(boolean isThere, Optional<BucketMarker> marker) {

    static final FoundMarker NOTHING = new FoundMarker(false, Optional.empty());

    enum State {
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

    State state(BucketMarker expected) {
        if (!isThere) {
            return State.MISSING;
        }
        if (marker.isEmpty()) {
            return State.UNREADABLE;
        }
        return marker.get().equals(expected) ? State.OURS : State.FOREIGN;
    }
}
