package docvault.service.db;

import java.sql.SQLException;

/**
 * The database gave no answer to a start check. The message of the cause can name the server, so
 * only its class may reach the log.
 */
public class DatabaseRefusedException extends RuntimeException {

    private static final long serialVersionUID = 1;

    DatabaseRefusedException(SQLException cause) {
        super(cause);
    }
}
