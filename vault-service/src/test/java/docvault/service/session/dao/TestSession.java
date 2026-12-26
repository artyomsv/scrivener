package docvault.service.session.dao;

import docvault.service.session.DeviceType;
import docvault.service.session.NewSession;
import docvault.service.session.VaultSessionId;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** A made-up session. Its locked key is one byte that opens nothing. */
record TestSession(VaultSessionId id, String sid, Instant totalEndsAt) {

    static TestSession lasting(Duration time) {
        Instant end = Instant.now().plus(time).truncatedTo(ChronoUnit.MILLIS);
        return new TestSession(new VaultSessionId(UUID.randomUUID()), "TEST-login", end);
    }

    /** The same cookie with another login. */
    TestSession withLogin(String other) {
        return new TestSession(id, other, totalEndsAt);
    }

    /** 32 bytes that belong only to this session. */
    byte[] lookupId() {
        return ByteBuffer.allocate(32)
                .putLong(id.value().getMostSignificantBits())
                .putLong(id.value().getLeastSignificantBits())
                .array();
    }

    NewSession row() {
        return new NewSession(id, lookupId(), sid, DeviceType.OTHER, new byte[] {1}, totalEndsAt);
    }
}
