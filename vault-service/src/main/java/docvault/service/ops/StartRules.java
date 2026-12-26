package docvault.service.ops;

import docvault.service.db.RoleRights;
import docvault.service.db.RowSecurity;
import docvault.service.db.SchemaAge;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** The start checks as pure functions (docs/spec/09, section 13). True means: the start goes on. */
final class StartRules {

    private static final Pattern ORIGIN =
            Pattern.compile(
                    "https://[a-z0-9]+(?:-+[a-z0-9]+)*(?:\\.[a-z0-9]+(?:-+[a-z0-9]+)*)*"
                            + "(?::(?<port>[1-9][0-9]{0,4}))?");

    private static final int MAX_PORT = 65_535;

    private static final Duration SHORTEST_DELETION_WAIT = Duration.ofDays(1);

    /** A browser leaves this port out of the header "Origin". */
    private static final int DEFAULT_PORT = 443;

    /** An address or a name. The length of a range has no leading zero, so 0 has no spelling. */
    private static final Pattern PROXY =
            Pattern.compile("[0-9A-Za-z.:\\[\\]-]+(?:/[1-9][0-9]{0,2})?");

    private static final Pattern REFUSED_OPTION =
            Pattern.compile(
                    "-agentlib:.*|-agentpath:.*|-javaagent:.*|-Xrun.*|-XX:StartFlightRecording.*"
                            + "|-XX:\\+FlightRecorder|-XX:\\+HeapDump.*"
                            + "|-Dcom\\.sun\\.management\\..*",
                    Pattern.DOTALL);

    /** A list of the good ones, so a number or a new name is refused. */
    private static final Set<String> LOG_LEVELS =
            Set.of("OFF", "FATAL", "SEVERE", "ERROR", "WARNING", "WARN", "INFO", "INHERIT");

    /** The number of a file in db/migration. Another spelling is not from us. */
    private static final Pattern SCHEMA = Pattern.compile("[1-9][0-9]{0,8}");

    private static final Set<String> ROLES = Set.of("docvault_app", "docvault_worker");

    private StartRules() {}

    /**
     * The service compares the header "Origin" with this text byte by byte. So only the spelling of
     * a browser is good: lower case, no slash at the end, and no port 443.
     */
    static boolean isOrigin(String text) {
        Matcher origin = ORIGIN.matcher(text);
        if (!origin.matches()) {
            return false;
        }
        String port = origin.group("port");
        return port == null
                || (Integer.parseInt(port) <= MAX_PORT && Integer.parseInt(port) != DEFAULT_PORT);
    }

    /** Without a login there is no cookie. With one, the default of Quarkus is not good enough. */
    static boolean isCookieSecure(boolean hasLogin, List<String> forced) {
        return !hasLogin || (!forced.isEmpty() && forced.stream().allMatch("true"::equals));
    }

    static boolean areProxiesValid(List<String> proxies) {
        return !proxies.isEmpty()
                && proxies.stream().allMatch(proxy -> PROXY.matcher(proxy.strip()).matches());
    }

    static boolean areOptionsPermitted(List<String> options) {
        return options.stream().noneMatch(option -> REFUSED_OPTION.matcher(option).matches());
    }

    static boolean areLogLevelsPermitted(List<String> levels) {
        return levels.stream()
                .allMatch(level -> LOG_LEVELS.contains(level.strip().toUpperCase(Locale.ROOT)));
    }

    /**
     * The daily work deletes an unfinished write after this time, so no write may still run then.
     */
    static boolean isLongerThanEachWrite(Duration unfinished, Duration longestWrite) {
        return unfinished.compareTo(longestWrite.multipliedBy(2)) >= 0;
    }

    /**
     * A fresh login alone can plan the deletion of an account. So the person must have some time to
     * see it and to cancel it.
     */
    static boolean isDeletionWaitLongEnough(Optional<Duration> wait) {
        return wait.isEmpty() || wait.get().compareTo(SHORTEST_DELETION_WAIT) >= 0;
    }

    /** An answer without one of the two roles proves nothing, so it is refused. */
    static boolean areRolesWeak(List<RoleRights> roles) {
        return roles.stream().map(RoleRights::role).collect(Collectors.toSet()).equals(ROLES)
                && roles.stream().noneMatch(RoleRights::areTooStrong);
    }

    /**
     * An older build starts on a newer schema when the database says that it still works there
     * (docs/spec/11, section 11.6). So the version before comes back without a restore.
     */
    static boolean doesSchemaFit(int build, SchemaAge schema) {
        if (!SCHEMA.matcher(schema.version()).matches()) {
            return false;
        }
        int version = Integer.parseInt(schema.version());
        return version == build
                || (version > build && schema.oldestApp() > 0 && schema.oldestApp() <= build);
    }

    /** An answer without a table proves nothing, so it is refused. */
    static boolean isRowSecurityOn(List<RowSecurity> tables) {
        return !tables.isEmpty()
                && tables.stream().allMatch(table -> table.enabled() && table.forced());
    }
}
