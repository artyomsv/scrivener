package docvault.service.db;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.Set;
import javax.sql.DataSource;

/**
 * Ends the work of a process at one of its calls to the outside (docs/spec/10, section 9.1). Each
 * commit and each question to S3 or Keycloak counts two times: before it, and after it but before
 * its answer. The product has no switch for this.
 */
public final class Stops {

    /** No code of the service catches it, so what is left is the same as after the end. */
    public static final class Stopped extends Error {
        private static final long serialVersionUID = 1;
    }

    /** It asks only the memory of the process. */
    private static final Set<String> NO_CALLS = Set.of("requireOpen");

    private final int moment;
    private int seen;
    private String place = "";

    private Stops(int moment) {
        this.moment = moment;
    }

    /**
     * @param moment 1 is before the first call, 2 is after it
     */
    public static Stops at(int moment) {
        return new Stops(moment);
    }

    public static Stops never() {
        return new Stops(0);
    }

    /** For example "after add". Empty while the work was not ended. */
    public String place() {
        return place;
    }

    public void before(String call) {
        count("before " + call);
    }

    public void after(String call) {
        count("after " + call);
    }

    private void count(String now) {
        seen++;
        if (seen == moment) {
            place = now;
            throw new Stopped();
        }
    }

    /** Before the commit, the database forgets the work, as after a lost connection. */
    public Sql sql(OneConnection connections) {
        return connections.through(pool ->
                FailingCommit.changed(
                        DataSource.class,
                        pool,
                        "getConnection",
                        () -> {
                            Connection real = pool.getConnection();
                            return FailingCommit.changed(
                                    Connection.class, real, "commit", () -> commit(real));
                        }));
    }

    private Object commit(Connection real) throws Exception {
        before("commit");
        real.commit();
        after("commit");
        return null;
    }

    /** The real object, and each call of it counts. */
    public <T> T around(Class<T> type, T real) {
        return type.cast(
                Proxy.newProxyInstance(
                        Stops.class.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, called, values) -> {
                            boolean counts = !NO_CALLS.contains(called.getName());
                            if (counts) {
                                before(called.getName());
                            }
                            try {
                                Object answer = called.invoke(real, values);
                                if (counts) {
                                    after(called.getName());
                                }
                                return answer;
                            } catch (InvocationTargetException e) {
                                throw e.getCause();
                            }
                        }));
    }
}
