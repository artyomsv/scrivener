package docvault.service.db;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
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
    private static final String NEW_EPOCH = "SET epoch = epoch + 1";

    /** Of no kind that the service tries again. */
    private static final String FAULT = "XX000";

    private static final String LOST = "08006";

    /** How many writes still work. Below zero: no fault is planted. */
    private final AtomicInteger good = new AtomicInteger(-1);

    private final AtomicReference<String> bad = new AtomicReference<>();
    private final AtomicReference<Lost> lost = new AtomicReference<>();
    private final AtomicReference<Foreign> foreign = new AtomicReference<>();
    private final AtomicReference<Later> later = new AtomicReference<>();

    /** SQL that comes after these statements, and before the transaction reads again. */
    private record Foreign(List<String> statements, String change) {}

    /** The commit of the transaction that has this statement. */
    private record Lost(String statement, LostCommit how) {}

    /** Work after the commit of the transaction that has this statement. */
    private record Later(String statement, Runnable work) {}

    /** What one transaction has done so far. */
    private static final class Seen {
        private LostCommit lost;
        private String change;
        private Runnable work = () -> {};
    }

    public Sql sql(Pools pools, SignedInUser user, ChangeSink changes) {
        return new Sql(() -> pool(pools.app()), pools::worker, user, changes);
    }

    /** The write after this many good ones fails, once. */
    public void failAfter(int writes) {
        good.set(writes);
    }

    /** Each write with this text fails, until {@link #heal}. */
    public void failAt(String write) {
        bad.set(write);
    }

    public void heal() {
        bad.set(null);
    }

    /** True when the planted fault has not come. Then no fault is planted any more. */
    public boolean wasNotNeeded() {
        return good.getAndSet(-1) >= 0;
    }

    /** The next key change does not hear the answer to its commit. */
    public void loseTheCommit(LostCommit how) {
        loseTheCommitOf(NEW_EPOCH, how);
    }

    /** The next transaction with this statement does not hear the answer to its commit. */
    public void loseTheCommitOf(String statement, LostCommit how) {
        lost.set(new Lost(statement, how));
    }

    /** After this write, the same transaction finds other rows, once. */
    public void changeAfter(String write, String change) {
        foreign.set(new Foreign(List.of(write), change));
    }

    /** The same, but only after this read that follows the write. */
    public void changeAfter(String write, String read, String change) {
        foreign.set(new Foreign(List.of(write, read), change));
    }

    /** The transaction with this statement ends, and its thread does this before it goes on. */
    public void afterTheCommitOf(String statement, Runnable work) {
        later.set(new Later(statement, work));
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
        Seen seen = new Seen();
        return proxy(
                Connection.class,
                real,
                (name, values, answer) -> {
                    if (name.equals("prepareStatement")) {
                        look(real, (String) values[0], seen);
                    }
                    if (!name.equals("commit")) {
                        return answer.get();
                    }
                    end(real, seen);
                    return null;
                });
    }

    private static void end(Connection real, Seen seen) throws SQLException {
        if (seen.lost == LostCommit.ROLLED_BACK) {
            real.rollback();
        } else {
            real.commit();
        }
        if (seen.lost != null) {
            throw new SQLException("TEST-fault", LOST);
        }
        seen.work.run();
    }

    private void look(Connection real, String sql, Seen seen) throws SQLException {
        boolean isWrite = WRITE.matcher(sql).find();
        if (!isWrite) {
            change(real, seen);
        }
        Lost next = lost.get();
        if (next != null && sql.contains(next.statement())) {
            lost.set(null);
            seen.lost = next.how();
        }
        Foreign after = foreign.get();
        if (after != null && sql.contains(after.statements().getFirst())) {
            List<String> left = after.statements().subList(1, after.statements().size());
            foreign.set(left.isEmpty() ? null : new Foreign(left, after.change()));
            seen.change = left.isEmpty() ? after.change() : null;
        }
        Later work = later.get();
        if (work != null && sql.contains(work.statement())) {
            later.set(null);
            seen.work = work.work();
        }
        String write = bad.get();
        if (isWrite && write != null && sql.contains(write)) {
            throw new SQLException("TEST-fault", FAULT);
        }
        if (isWrite && good.getAndUpdate(left -> Math.max(left - 1, -1)) == 0) {
            throw new SQLException("TEST-fault", FAULT);
        }
    }

    private static void change(Connection real, Seen seen) throws SQLException {
        String change = seen.change;
        seen.change = null;
        if (change == null) {
            return;
        }
        try (Statement statement = real.createStatement()) {
            if (statement.executeUpdate(change) != 1) {
                throw new IllegalStateException("not one row: " + change);
            }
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
