package docvault.service.storage;

import java.time.Instant;
import java.util.Optional;

/**
 * One line of the list of a bucket.
 *
 * @param name empty when the key has another form. Our code never wrote such a file
 * @param changed when S3 got the file, by the clock of S3. A copy of a bucket gives a new time
 */
record ListedFile(Optional<ObjectName> name, Instant changed) {}
