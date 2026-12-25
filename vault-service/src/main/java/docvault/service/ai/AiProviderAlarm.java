package docvault.service.ai;

import docvault.service.log.CodeField;
import docvault.service.log.Field;
import docvault.service.log.LogEvent;
import docvault.service.log.ProviderField;
import docvault.service.log.SafeLog;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Tells the operator at the start which provider stays off, and which price is old. A line has only
 * the ID and a code. The start goes on.
 */
@Singleton
class AiProviderAlarm {

    void started(@Observes StartupEvent event, AiProviders providers) {
        write(providers.notes(LocalDate.now(ZoneOffset.UTC)));
    }

    static void write(List<ProviderNote> notes) {
        for (ProviderNote note : notes) {
            List<Field> list = new ArrayList<>();
            note.provider()
                    .ifPresent(id -> list.add(new ProviderField(ProviderField.Name.PROVIDER, id)));
            list.add(new CodeField(CodeField.Name.FAILURE_CODE, note.fault()));
            Field[] fields = list.toArray(Field[]::new);
            if (note.fault().isWarning()) {
                SafeLog.warn(LogEvent.AI_PROVIDER_WARNED, fields);
            } else {
                SafeLog.error(LogEvent.AI_PROVIDER_OFF, null, fields);
            }
        }
    }
}
