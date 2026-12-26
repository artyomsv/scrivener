package docvault.service.session;

import java.time.Instant;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One line of the list of vault sessions (docs/spec/03, section 9). The lookup ID and the "sid" of
 * the row are not here, because they never leave the service.
 *
 * @param current true for the session of the browser that asks
 */
@Schema(
        requiredProperties = {
            "id",
            "current",
            "deviceType",
            "startedAt",
            "lastActiveAt",
            "idleEndsAt",
            "totalEndsAt"
        })
public record SessionView(
        UUID id,
        boolean current,
        DeviceType deviceType,
        Instant startedAt,
        Instant lastActiveAt,
        Instant idleEndsAt,
        Instant totalEndsAt,
        String secret) {

    static SessionView of(ListedSession session) {
        return new SessionView(
                session.id().value(),
                session.isOfThisBrowser(),
                session.device(),
                session.startedAt(),
                session.lastActiveAt(),
                session.ends().idleEndsAt(),
                session.ends().totalEndsAt(),
                session.secret());
    }
}
