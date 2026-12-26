package docvault.service.accesslog;

import docvault.service.accesslog.dao.AccessLogDao;
import docvault.service.db.Tx;

/** An access log that takes no line. */
public final class FullAccessLog {

    private FullAccessLog() {}

    public static AccessLog make() {
        return new AccessLog(
                new AccessLogDao() {
                    @Override
                    public void add(Tx tx, AccessEvent event) {
                        throw new IllegalStateException("CANARY-message");
                    }
                });
    }
}
