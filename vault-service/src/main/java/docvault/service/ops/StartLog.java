package docvault.service.ops;

import docvault.service.log.CommitField;
import docvault.service.log.CommitId;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Writes the first line of the log. An image knows its commit; a local run has none. */
@Singleton
class StartLog {

    void started(
            @Observes StartupEvent event,
            @ConfigProperty(name = "docvault.build.commit") Optional<String> commit) {
        if (commit.isPresent()) {
            CommitId id = new CommitId(commit.get());
            SafeLog.info(LogEvent.SERVICE_STARTED, new CommitField(CommitField.Name.COMMIT, id));
        } else {
            SafeLog.info(LogEvent.SERVICE_STARTED);
        }
    }
}
