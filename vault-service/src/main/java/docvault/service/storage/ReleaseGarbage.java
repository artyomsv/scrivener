package docvault.service.storage;

import docvault.service.db.Sql;
import docvault.service.db.WorkerSql;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.storage.dao.InstallationDao;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;

/**
 * The command "release-garbage" (docs/spec/02, section 12.3). A person has looked at a stop and
 * repeats the number of files without a row from the log, so nobody permits more than they saw.
 */
public final class ReleaseGarbage {

    /** Why the command failed. */
    enum Fault {
        COMMAND_NOT_VALID,
        DATABASE_CONFIG_NOT_VALID,
        DATABASE_REFUSED,
        /** A permission before a stop would switch the brake off. */
        NOT_STOPPED;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private static final Pattern NUMBER = Pattern.compile("0|[1-9][0-9]{0,5}");

    private ReleaseGarbage() {}

    /** Gives the exit code. */
    public static int run(Map<String, String> environment, List<String> words) {
        if (!isValid(words)) {
            return failed(Fault.COMMAND_NOT_VALID, null);
        }
        Optional<Sql> sql = WorkerSql.of(environment);
        if (sql.isEmpty()) {
            return failed(Fault.DATABASE_CONFIG_NOT_VALID, null);
        }
        InstallationDao installation = new InstallationDao();
        return run(
                words, number -> sql.get().asWorker(tx -> installation.releaseGarbage(tx, number)));
    }

    /**
     * @param release false when nothing is stopped
     */
    static int run(List<String> words, IntPredicate release) {
        if (!isValid(words)) {
            return failed(Fault.COMMAND_NOT_VALID, null);
        }
        int number = Integer.parseInt(words.getFirst());
        try {
            if (!release.test(number)) {
                return failed(Fault.NOT_STOPPED, null);
            }
        } catch (RuntimeException e) {
            return failed(Fault.DATABASE_REFUSED, e);
        }
        SafeLog.info(
                LogEvent.OBJECT_GARBAGE_RELEASED, new NumberField(NumberField.Name.COUNT, number));
        return 0;
    }

    private static boolean isValid(List<String> words) {
        return words.size() == 1 && NUMBER.matcher(words.getFirst()).matches();
    }

    private static int failed(Fault fault, RuntimeException cause) {
        SafeLog.error(
                LogEvent.OBJECT_GARBAGE_RELEASE_FAILED,
                cause,
                new CodeField(CodeField.Name.FAILURE_CODE, fault));
        return 1;
    }
}
