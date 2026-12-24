package docvault.service;

import docvault.service.db.Migrate;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.ops.StartFault;
import io.quarkus.runtime.Quarkus;
import io.quarkus.runtime.annotations.QuarkusMain;

/** Without a word it starts the service. The word "migrate" starts only the migrations. */
@QuarkusMain
public class Main {

    public static void main(String... words) {
        if (words.length == 0) {
            Quarkus.run();
        } else if (words.length == 1 && words[0].equals("migrate")) {
            System.exit(Migrate.run(System.getenv()));
        } else {
            SafeLog.error(
                    LogEvent.START_REFUSED,
                    null,
                    new CodeField(CodeField.Name.FAILURE_CODE, StartFault.COMMAND_UNKNOWN));
            System.exit(1);
        }
    }
}
