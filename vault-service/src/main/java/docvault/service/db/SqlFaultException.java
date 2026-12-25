package docvault.service.db;

import java.sql.SQLException;

/**
 * Carries a fault of the database out of a block, so that no service needs a class of java.sql.
 * {@link Sql} catches it. The message of the cause can hold a value, so nobody may read it.
 */
final class SqlFaultException extends RuntimeException {

    private static final long serialVersionUID = 1;

    private final SQLException fault;

    SqlFaultException(SQLException fault) {
        super(fault);
        this.fault = fault;
    }

    SQLException fault() {
        return fault;
    }
}
