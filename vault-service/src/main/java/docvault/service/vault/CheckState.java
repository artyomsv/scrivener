package docvault.service.vault;

import java.util.Optional;

/**
 * Where a check is (README, section 9.4). Only the right unlock key leads to PASSED, and only
 * PASSED leads to USED.
 */
public enum CheckState {
    STARTED,
    PASSED,
    USED,
    FAILED,
    EXPIRED;

    /** Empty when the specification does not name this change. */
    Optional<CheckState> after(CheckEvent event) {
        return switch (this) {
            case STARTED ->
                    switch (event) {
                        case KEY_RIGHT -> Optional.of(PASSED);
                        case KEY_WRONG -> Optional.of(FAILED);
                        case NEWER_CHECK -> Optional.of(EXPIRED);
                        case USE -> Optional.empty();
                    };
            case PASSED -> event == CheckEvent.USE ? Optional.of(USED) : Optional.empty();
            case USED, FAILED, EXPIRED -> Optional.empty();
        };
    }

    boolean canExpire() {
        return this == STARTED || this == PASSED;
    }
}
