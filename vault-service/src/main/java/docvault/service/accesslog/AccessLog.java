package docvault.service.accesslog;

import docvault.service.accesslog.dao.AccessLogDao;
import docvault.service.db.Tx;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;

/** Where the other features write what happened (docs/spec/README, section 18). */
@Singleton
public class AccessLog {

    private final AccessLogDao dao;

    @Inject
    AccessLog(AccessLogDao dao) {
        this.dao = dao;
    }

    /** Adds a line in the transaction of the action, so none of the two is there alone. */
    public void add(Tx tx, AccessEvent event) {
        dao.add(tx, event);
    }

    /**
     * Adds the line only when the same record has none for this action and session. The caller
     * holds the row of the session, else two requests at the same time would both add one.
     */
    public void addOnce(Tx tx, AccessEvent event) {
        if (!dao.has(tx, event)) {
            dao.add(tx, event);
        }
    }

    /**
     * The own lines below this ID, the newest first. Another line that comes in between changes
     * nothing in the next answer.
     */
    public List<AccessLogEntry> before(Tx tx, long id, int most) {
        return dao.before(tx, id, most);
    }
}
