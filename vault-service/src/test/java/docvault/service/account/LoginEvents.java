package docvault.service.account;

import io.quarkus.oidc.SecurityEvent;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.ObservesAsync;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** What Quarkus and Logout tell about logins. It exists only in the tests. */
@Singleton
class LoginEvents {

    private final List<LoginEnded> ended = new CopyOnWriteArrayList<>();
    private final List<SecurityEvent.Type> types = new CopyOnWriteArrayList<>();

    void observe(@ObservesAsync LoginEnded event) {
        ended.add(event);
    }

    void observe(@Observes SecurityEvent event) {
        types.add(event.getEventType());
    }

    /** The toString of an event shows nothing of the person. */
    List<LoginEnded> ended() {
        return ended;
    }

    boolean has(SecurityEvent.Type type) {
        return types.contains(type);
    }

    void clear() {
        ended.clear();
        types.clear();
    }
}
