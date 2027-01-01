package docvault.service.session;

import java.util.Optional;

/**
 * The person has ended all vault sessions, with "Lock everywhere", with the deletion of the account
 * or with a logout. It comes after their rows are gone. A lock of one browser and the end of the
 * time give no such event.
 *
 * @param sid only for a logout: the sessions of this login have ended, and those of others can stay
 */
// holds content
public record SessionsEnded(String sub, Optional<String> sid) {

    /** True when this login has no session any more. */
    public boolean isOf(String otherSub, String otherSid) {
        return sub.equals(otherSub) && sid.stream().allMatch(otherSid::equals);
    }

    @Override
    public String toString() {
        return "SessionsEnded[]";
    }
}
