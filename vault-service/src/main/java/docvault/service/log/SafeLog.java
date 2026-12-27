package docvault.service.log;

import io.vertx.core.json.JsonObject;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.regex.Pattern;
import org.eclipse.microprofile.config.ConfigProvider;

/**
 * The only way to the log (docs/spec/09, sections 16.1 and 16.2). It writes one JSON object per
 * line. No method takes a text, so no content of a user can come into the log by mistake.
 */
public final class SafeLog {

    private static final String SERVICE = "vault-service";
    private static final String VERSION =
            ConfigProvider.getConfig()
                    .getOptionalValue("quarkus.application.version", String.class)
                    .orElse("unknown");

    /** A logger normally has the name of a class. Another name could hold content. */
    private static final Pattern LOGGER_NAME =
            Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)*");

    private static final int MOST_LOGGER_NAME = 200;

    enum Level {
        INFO,
        WARN,
        ERROR
    }

    private SafeLog() {}

    public static void info(LogEvent event, Field... fields) {
        write(line(Level.INFO, event, fields));
    }

    public static void warn(LogEvent event, Field... fields) {
        write(line(Level.WARN, event, fields));
    }

    /** For a fault that the service repairs by itself. It writes as little of it as an error. */
    public static void warn(LogEvent event, Throwable cause, Field... fields) {
        JsonObject line = line(Level.WARN, event, fields);
        addCause(line, cause);
        write(line);
    }

    /**
     * Writes only the class of the cause and the place in our code, never its message. The cause
     * may be null, as {@link Throwable#getCause()} gives it. Then the line has neither of the two.
     */
    public static void error(LogEvent event, Throwable cause, Field... fields) {
        JsonObject line = line(Level.ERROR, event, fields);
        if (cause != null) {
            addCause(line, cause);
        }
        write(line);
    }

    /** A line for a record of a library. There is no parameter for its message. */
    static void library(Level level, String logger, Throwable cause) {
        boolean known =
                logger != null
                        && logger.length() <= MOST_LOGGER_NAME
                        && LOGGER_NAME.matcher(logger).matches();
        JsonObject line = line(level, LogEvent.LIBRARY).put("logger", known ? logger : "other");
        if (cause != null) {
            addCause(line, cause);
        }
        write(line);
    }

    private static void addCause(JsonObject line, Throwable cause) {
        line.put("errorClass", cause.getClass().getName());
        Arrays.stream(cause.getStackTrace())
                .filter(frame -> frame.getClassName().startsWith("docvault."))
                .findFirst()
                .map(frame -> frame.getClassName() + ":" + frame.getLineNumber())
                .ifPresent(place -> line.put("errorAt", place));
    }

    private static JsonObject line(Level level, LogEvent event, Field... fields) {
        JsonObject line =
                new JsonObject()
                        .put("ts", Instant.now().truncatedTo(ChronoUnit.MILLIS).toString())
                        .put("level", level.name())
                        .put("service", SERVICE)
                        .put("version", VERSION)
                        .put("event", event.code());
        for (Field field : fields) {
            line.put(field.key(), field.value());
        }
        return line;
    }

    private static void write(JsonObject line) {
        System.out.println(line.encode());
    }
}
