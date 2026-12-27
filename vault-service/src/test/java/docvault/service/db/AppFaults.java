package docvault.service.db;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import javax.sql.DataSource;

/** The database of the running service, with one planted fault. */
public final class AppFaults {

    /** What the commit of a key change does before the connection is lost. */
    public enum LostCommit {
        DONE,
        ROLLED_BACK
    }

    private static final Pattern WRITE = Pattern.compile("^\\s*(INSERT|UPDATE|DELETE)\\b");
    private static final Pattern NEW_EPOCH = Pattern.compile("SET epoch = epoch \\+ 1");

    /** Of no kind that the service tries again. */
    private static final String FAULT = "XX000";

    private static final String LOST = "08006";

    /** How many writes still work. Below zero: no fault is planted. */
    private final AtomicInteger good = new AtomicInteger(-1);

    private final AtomicReference<LostCommit> lost = new AtomicReference<>();

    public Sql sql(Pools pools, SignedInUser user, ChangeSink changes) {
        return new Sql(() -> pool(pools.app()), pools::worker, user, changes);
    }

    /** The write after this many good ones fails, once. */
    public void failAfter(int writes) {
        good.set(writes);
    }

    /** True when the planted fault has not come. Then no fault is planted any more. */
    public boolean wasNotNeeded() {
        return good.getAndSet(-1) >= 0;
    }

    /** The next key change does not hear the answer to its commit. */
    public void loseTheCommit(LostCommit how) {
        lost.set(how);
    }

    private DataSource pool(DataSource real) {
        return proxy(
                DataSource.class,
                real,
                (name, values, answer) ->
                        name.equals("getConnection")
                                ? connection((Connection) answer.get())
                                : answer.get());
    }

    private Connection connection(Connection real) {
        AtomicReference<LostCommit> own = new AtomicReference<>();
        return proxy(
                Connection.class,
                real,
                (name, values, answer) -> {
                    if (name.equals("prepareStatement")) {
                        look((String) values[0], own);
                    }
                    if (name.equals("commit") && own.get() != null) {
                        if (own.get() == LostCommit.DONE) {
                            real.commit();
                        } else {
                            real.rollback();
                        }
                        throw new SQLException("TEST-fault", LOST);
                    }
                    return answer.get();
                });
    }

    private void look(String sql, AtomicReference<LostCommit> own) throws SQLException {
        if (NEW_EPOCH.matcher(sql).find()) {
            own.set(lost.getAndSet(null));
        }
        if (WRITE.matcher(sql).find() && good.getAndUpdate(left -> Math.max(left - 1, -1)) == 0) {
            throw new SQLException("TEST-fault", FAULT);
        }
    }

    private interface Answer {
        Object get() throws Exception;
    }

    private interface Step {
        Object of(String method, Object[] values, Answer answer) throws Exception;
    }

    private static <T> T proxy(Class<T> type, T real, Step step) {
        return type.cast(
                Proxy.newProxyInstance(
                        AppFaults.class.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, called, values) ->
                                step.of(
                                        called.getName(),
                                        values,
                                        () -> {
                                            try {
                                                return called.invoke(real, values);
                                            } catch (InvocationTargetException e) {
                                                throw e.getCause() instanceof Exception fault
                                                        ? fault
                                                        : e;
                                            }
                                        })));
    }
}
