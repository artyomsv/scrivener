package docvault.service.ops;

import java.util.Locale;

/** Why the file with the version is not used (docs/spec/11, section 11.4). */
enum ReleaseFault {
    RELEASE_FILE_NOT_VALID,
    RELEASE_FILE_UNREADABLE;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
