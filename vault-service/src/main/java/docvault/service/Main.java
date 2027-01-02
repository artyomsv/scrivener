package docvault.service;

import docvault.service.db.Migrate;
import docvault.service.deletion.ConfirmDeleteList;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.ops.EndOfStart;
import docvault.service.ops.StartFault;
import docvault.service.storage.MarkStorage;
import docvault.service.storage.ReleaseGarbage;
import io.quarkus.runtime.Quarkus;
import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;
import jakarta.enterprise.inject.spi.CDI;
import java.util.List;

/**
 * Without a word it starts the service. The word "migrate" starts only the migrations,
 * "mark-storage" looks at the buckets, "release-garbage" ends a stop, and "confirm-delete-list" says
 * yes to the delete list after a restore.
 */
@QuarkusMain
public class Main {

    public static void main(String... words) {
        if (words.length == 0) {
            Quarkus.run(Service.class);
        } else if (words.length == 1 && words[0].equals("migrate")) {
            System.exit(Migrate.run(System.getenv()));
        } else if (words[0].equals("mark-storage")) {
            List<String> wish = List.of(words).subList(1, words.length);
            System.exit(MarkStorage.run(System.getenv(), wish));
        } else if (words[0].equals("release-garbage")) {
            List<String> number = List.of(words).subList(1, words.length);
            System.exit(ReleaseGarbage.run(System.getenv(), number));
        } else if (words[0].equals("confirm-delete-list")) {
            List<String> wish = List.of(words).subList(1, words.length);
            System.exit(ConfirmDeleteList.run(System.getenv(), wish));
        } else {
            SafeLog.error(
                    LogEvent.START_REFUSED,
                    null,
                    new CodeField(CodeField.Name.FAILURE_CODE, StartFault.COMMAND_UNKNOWN));
            System.exit(1);
        }
    }

    /** Quarkus calls it when all ports are open. A fault before that is still readable. */
    public static final class Service implements QuarkusApplication {

        @Override
        public int run(String... words) {
            CDI.current().select(EndOfStart.class).get().reach();
            Quarkus.waitForExit();
            return 0;
        }
    }
}
