package docvault.service.ops;

import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * The version of the release. Nobody knows it when the image is built, so it comes from a mounted
 * file. A question reads the file again when the last reading is older than the fixed interval.
 */
@Singleton
public class ReleaseVersion {

    private static final int MAX_BYTES = 64;

    private static final Pattern FORM =
            Pattern.compile("(?:0|[1-9][0-9]{0,5})(?:\\.(?:0|[1-9][0-9]{0,5})){2}\n?");

    private final ReleaseConfig config;
    private final LongSupplier nanoTime;

    /** Null before the first reading. */
    private Long readAt;

    private String version;
    private ReleaseFault fault;

    @Inject
    ReleaseVersion(ReleaseConfig config) {
        this(config, System::nanoTime);
    }

    ReleaseVersion(ReleaseConfig config, LongSupplier nanoTime) {
        this.config = config;
        this.nanoTime = nanoTime;
        this.version = config.defaultText();
    }

    /** With a wrong file it stays the last good version, or the default text. */
    public synchronized String current() {
        long now = nanoTime.getAsLong();
        if (readAt == null || now - readAt >= config.readEvery().toNanos()) {
            readAt = now;
            config.versionFile().ifPresent(this::read);
        }
        return version;
    }

    private void read(Path file) {
        try (InputStream content = Files.newInputStream(file)) {
            byte[] bytes = content.readNBytes(MAX_BYTES + 1);
            String text = new String(bytes, StandardCharsets.UTF_8);
            if (bytes.length > MAX_BYTES || !FORM.matcher(text).matches()) {
                refuse(ReleaseFault.RELEASE_FILE_NOT_VALID);
            } else {
                accept(text.strip());
            }
        } catch (NoSuchFileException e) {
            accept(config.defaultText());
        } catch (IOException e) {
            refuse(ReleaseFault.RELEASE_FILE_UNREADABLE);
        }
    }

    private void accept(String text) {
        version = text;
        fault = null;
    }

    /** One line per fault, not one per reading. */
    private void refuse(ReleaseFault next) {
        if (next != fault) {
            SafeLog.error(
                    LogEvent.RELEASE_FILE_REFUSED,
                    null,
                    new CodeField(CodeField.Name.FAILURE_CODE, next));
        }
        fault = next;
    }
}
