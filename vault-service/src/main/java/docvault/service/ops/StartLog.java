package docvault.service.ops;

import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;

/** Writes the first line of the log. Each line holds the version, so the start needs no field. */
@Singleton
class StartLog {

    void started(@Observes StartupEvent event) {
        SafeLog.info(LogEvent.SERVICE_STARTED);
    }
}
