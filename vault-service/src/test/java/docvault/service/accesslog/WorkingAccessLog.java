package docvault.service.accesslog;

import docvault.service.accesslog.dao.AccessLogDao;

/** The access log of the service, for a test without Quarkus. */
public final class WorkingAccessLog {

    private WorkingAccessLog() {}

    public static AccessLog make() {
        return new AccessLog(new AccessLogDao());
    }
}
