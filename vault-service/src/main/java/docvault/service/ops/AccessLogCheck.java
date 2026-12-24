package docvault.service.ops;

import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Start check 14 of docs/spec/09, section 13. The access log of Quarkus writes real paths. */
@Singleton
class AccessLogCheck {

    void check(
            @Observes @Priority(1) StartupEvent event,
            @ConfigProperty(name = "quarkus.http.access-log.enabled") boolean enabled) {
        if (enabled) {
            SafeLog.error(
                    LogEvent.START_REFUSED,
                    null,
                    new CodeField(CodeField.Name.FAILURE_CODE, StartFault.ACCESS_LOG_REFUSED));
            throw new IllegalStateException("quarkus.http.access-log.enabled must be false");
        }
    }
}
