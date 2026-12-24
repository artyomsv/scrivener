package docvault.service.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.jboss.logmanager.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class LibraryLogTest {

    private static final String NAME = "test.library.Parser";
    private static final String MESSAGE = "CANARY-message";

    private final Logger logger = Logger.getLogger(NAME);
    private final Logger root = Logger.getLogger("");
    private final Messages messages = new Messages();
    private final Thread.UncaughtExceptionHandler previous =
            Thread.getDefaultUncaughtExceptionHandler();
    private Handler[] handlers;

    /** Stands for the handlers that the configuration of Quarkus asks for. */
    private static final class Messages extends Handler {

        private final List<String> texts = new ArrayList<>();

        @Override
        public void publish(LogRecord entry) {
            texts.add(entry.getMessage());
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
    }

    @BeforeEach
    void startLikeQuarkus() {
        logger.setLevel(Level.ALL);
        handlers = root.getHandlers();
        root.setHandlers(new Handler[] {messages});
    }

    @AfterEach
    void putBack() {
        logger.setLevel(null);
        root.setHandlers(handlers);
        Thread.setDefaultUncaughtExceptionHandler(previous);
    }

    @Test
    void theMessageIsReadableDuringTheStartAndGoneAfterIt() {
        Runnable planted = () -> logger.log(Level.SEVERE, MESSAGE, new CanaryFault(MESSAGE, null));

        assertEquals(List.of(), LogLines.of(planted));
        assertEquals(List.of(MESSAGE), messages.texts);

        LibraryLog.takeOver();
        JsonObject line = onlyLine(planted);

        assertEquals(List.of(MESSAGE), messages.texts);
        assertFalse(line.encode().contains("CANARY-"), line::encode);
        assertEquals("library", line.getString("event"));
        assertEquals("ERROR", line.getString("level"));
        assertEquals(NAME, line.getString("logger"));
        assertEquals(CanaryFault.class.getName(), line.getString("errorClass"));
        assertTrue(
                line.getString("errorAt").matches(getClass().getName() + ":[0-9]+"), line::encode);
        assertEquals(
                Set.of(
                        "ts",
                        "level",
                        "service",
                        "version",
                        "event",
                        "logger",
                        "errorClass",
                        "errorAt"),
                line.fieldNames());
    }

    /** As with the keys quarkus.log.category."...".handlers and use-parent-handlers. */
    @Test
    void noOtherHandlerIsLeft() {
        logger.addHandler(messages);
        logger.setUseParentHandlers(false);

        LibraryLog.takeOver();

        assertEquals("library", onlyLine(() -> logger.warning(MESSAGE)).getString("event"));
        assertEquals(List.of(), messages.texts);
    }

    @Test
    void aDeepChainOfCausesGivesOneShortLine() {
        CanaryFault deep = new CanaryFault(MESSAGE, null);
        for (int depth = 0; depth < 10_000; depth++) {
            deep = new CanaryFault(MESSAGE + depth, deep);
        }
        CanaryFault circle = new CanaryFault(MESSAGE, null);
        circle.initCause(new CanaryFault(MESSAGE, circle));
        circle.addSuppressed(new CanaryFault(MESSAGE, null));
        LibraryLog.takeOver();

        for (Throwable fault : List.of(deep, circle)) {
            JsonObject line = onlyLine(() -> logger.log(Level.WARNING, MESSAGE, fault));

            assertFalse(line.encode().contains("CANARY-"), line::encode);
            assertEquals("WARN", line.getString("level"));
            assertEquals(CanaryFault.class.getName(), line.getString("errorClass"));
        }
    }

    @ParameterizedTest
    @CsvSource({"INFO, INFO", "WARNING, WARN", "SEVERE, ERROR"})
    void eachLevelHasItsNameInTheLog(String level, String name) {
        LibraryLog.takeOver();

        JsonObject line = onlyLine(() -> logger.log(Level.parse(level), MESSAGE));

        assertEquals(name, line.getString("level"));
        assertFalse(line.containsKey("errorClass"), line::encode);
    }

    @Test
    void aLevelBelowInfoIsDropped() {
        LibraryLog.takeOver();

        assertEquals(List.of(), LogLines.of(() -> logger.fine(MESSAGE)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CANARY-name", "a b", "test..Parser", "test.Parser/0", "8.a"})
    void aLoggerWithAnotherNameThanAClassIsOther(String name) {
        LibraryLog.takeOver();

        JsonObject line = onlyLine(() -> Logger.getLogger(name).warning(MESSAGE));

        assertEquals("other", line.getString("logger"));
    }

    @Test
    void aFaultThatEndsAThreadShowsNoMessage() {
        LibraryLog.takeOver();
        Thread thread =
                new Thread(() -> {
                    throw new CanaryFault(MESSAGE, null);
                });

        JsonObject line =
                onlyLine(() -> {
                    thread.start();
                    join(thread);
                });

        assertFalse(line.encode().contains("CANARY-"), line::encode);
        assertEquals("java.lang.Thread", line.getString("logger"));
        assertEquals(CanaryFault.class.getName(), line.getString("errorClass"));
    }

    private static void join(Thread thread) {
        try {
            thread.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonObject onlyLine(Runnable action) {
        List<JsonObject> lines = LogLines.of(action);
        assertEquals(1, lines.size(), lines::toString);
        return lines.getFirst();
    }

    /** Its text says the content too, as a careless library does it. */
    private static final class CanaryFault extends RuntimeException {

        private static final long serialVersionUID = 1;

        CanaryFault(String message, Throwable cause) {
            super(message);
            if (cause != null) {
                initCause(cause);
            }
        }

        @Override
        public String toString() {
            return MESSAGE;
        }
    }
}
