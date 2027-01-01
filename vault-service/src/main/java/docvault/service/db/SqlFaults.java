package docvault.service.db;

import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.log.SqlField;
import docvault.service.log.SqlName;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;

/** What a fault of the database means for the request (docs/spec/02, section 4). */
final class SqlFaults {

    /** The state of a fault that came before there was a connection. */
    static final String NO_CONNECTION = "08001";

    /** Our own code of the trigger that refuses an old epoch. */
    private static final String OLD_EPOCH = "DV001";

    /** Our own code of the trigger that refuses a new key while the account is deleted. */
    private static final String CLOSING = "DV002";

    private static final String NOT_UNIQUE = "23505";

    /** A serialisation fault and a deadlock. */
    private static final Set<String> COLLISIONS = Set.of("40001", "40P01");

    /** A time limit, a lock limit, too many connections, and a server that stops or starts. */
    private static final Set<String> NOT_NOW =
            Set.of("57014", "55P03", "53300", "57P01", "57P02", "57P03");

    private static final String CONNECTION_CLASS = "08";

    private SqlFaults() {}

    /** A second run of the whole block can end well. */
    static boolean canRepeat(SQLException fault) {
        String state = stateOf(fault);
        return state.equals(OLD_EPOCH) || COLLISIONS.contains(state);
    }

    /** Writes a line only for a fault in our code. No message of the server goes anywhere. */
    static Refusal toRefusal(SQLException fault) {
        String state = stateOf(fault);
        String constraint = constraintOf(fault);
        if (state.equals(OLD_EPOCH)) {
            return new Refusal(ErrorCode.KEY_CHANGE_RUNNING);
        }
        if (state.equals(CLOSING)) {
            return new Refusal(ErrorCode.ACCOUNT_CLOSING);
        }
        if (COLLISIONS.contains(state)
                || NOT_NOW.contains(state)
                || state.startsWith(CONNECTION_CLASS)) {
            return new Refusal(ErrorCode.SERVICE_UNAVAILABLE);
        }
        if (state.equals(NOT_UNIQUE) && constraint.equals("unlock_method_one_new_uq")) {
            return new Refusal(ErrorCode.STATE_CONFLICT);
        }
        if (state.equals(NOT_UNIQUE) && constraint.equals("key_change_one_running_uq")) {
            return new Refusal(ErrorCode.KEY_CHANGE_RUNNING);
        }
        write(state, constraint);
        return new Refusal(ErrorCode.INTERNAL_ERROR);
    }

    private static void write(String state, String constraint) {
        List<SqlField> fields = new ArrayList<>();
        SqlName.of(state)
                .ifPresent(name -> fields.add(new SqlField(SqlField.Name.SQL_STATE, name)));
        SqlName.of(constraint)
                .ifPresent(name -> fields.add(new SqlField(SqlField.Name.CONSTRAINT, name)));
        SafeLog.error(LogEvent.DATABASE_FAULT, null, fields.toArray(new SqlField[0]));
    }

    private static String stateOf(SQLException fault) {
        return Optional.ofNullable(fault.getSQLState()).orElse("");
    }

    /** A fault of a batch has the answer of the server only in the next exception. */
    private static String constraintOf(SQLException fault) {
        for (Throwable part : fault) {
            if (part instanceof PSQLException answer) {
                ServerErrorMessage server = answer.getServerErrorMessage();
                if (server != null && server.getConstraint() != null) {
                    return server.getConstraint();
                }
            }
        }
        return "";
    }
}
