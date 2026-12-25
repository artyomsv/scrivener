package docvault.service.db;

/**
 * What happens in one transaction. After a deadlock it runs a second time, so it changes nothing
 * but the database.
 */
@FunctionalInterface
public interface Work<T> {

    T in(Tx tx);
}
