package docvault.service.account;

/**
 * A person has logged out. Who holds vault sessions observes this event and ends all sessions with
 * this "sub" and "sid" before the method ends. It comes on a thread that must not wait.
 */
// holds content
public record LoginEnded(String sub, String sid) {

    @Override
    public String toString() {
        return "LoginEnded";
    }
}
