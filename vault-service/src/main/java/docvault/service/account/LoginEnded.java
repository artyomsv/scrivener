package docvault.service.account;

/**
 * A person has logged out. Who holds vault sessions observes this event with "ObservesAsync" and
 * ends all sessions with this "sub" and "sid". The answer to the browser waits for it, but not
 * longer than {@link Logout#LIMIT}.
 */
// holds content
public record LoginEnded(String sub, String sid) {

    @Override
    public String toString() {
        return "LoginEnded";
    }
}
