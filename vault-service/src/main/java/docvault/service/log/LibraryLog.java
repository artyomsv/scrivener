package docvault.service.log;

import java.util.Collections;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.jboss.logmanager.LogContext;
import org.jboss.logmanager.Logger;

/**
 * The second wall of the log (docs/spec/09, section 16.3). A library can put a part of a document
 * into its message, so this handler never reads the message.
 */
public final class LibraryLog extends Handler {

    private LibraryLog() {}

    /**
     * Replaces every other handler, also one that the configuration added for a file, a server or
     * one category. Before this call, Quarkus writes the full messages of the start.
     */
    public static void takeOver() {
        LogContext context = LogContext.getLogContext();
        for (String name : Collections.list(context.getLoggerNames())) {
            Logger logger = context.getLoggerIfExists(name);
            if (logger != null && !name.isEmpty()) {
                logger.clearHandlers();
                logger.setUseParentHandlers(true);
            }
        }
        // Also without the handler of Quarkus: at the stop it prints messages that came too late.
        context.getLogger("").setHandlers(new Handler[] {new LibraryLog()});

        // Without this line, Java prints the message of a fault that ends a thread.
        Thread.setDefaultUncaughtExceptionHandler((thread, cause) ->
                SafeLog.library(SafeLog.Level.ERROR, Thread.class.getName(), cause));
    }

    /** A level below INFO is dropped, whatever the configuration says. */
    @Override
    public void publish(LogRecord entry) {
        int level = entry.getLevel().intValue();
        if (level >= Level.SEVERE.intValue()) {
            write(SafeLog.Level.ERROR, entry);
        } else if (level >= Level.WARNING.intValue()) {
            write(SafeLog.Level.WARN, entry);
        } else if (level >= Level.INFO.intValue()) {
            write(SafeLog.Level.INFO, entry);
        }
    }

    private static void write(SafeLog.Level level, LogRecord entry) {
        SafeLog.library(level, entry.getLoggerName(), entry.getThrown());
    }

    @Override
    public void flush() {}

    @Override
    public void close() {}
}
