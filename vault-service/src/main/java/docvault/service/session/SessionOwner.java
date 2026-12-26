package docvault.service.session;

import docvault.service.account.LoginEnded;
import docvault.service.db.KnownUser;

/**
 * The user whose sessions end without a request of this user: after a logout, or because their time
 * is over. The "sub" comes from the signed token of the login or from the session row, never from
 * something that a browser sent.
 */
// holds content
record SessionOwner(String sub) implements KnownUser {

    static SessionOwner of(LoginEnded login) {
        return new SessionOwner(login.sub());
    }

    @Override
    public String toString() {
        return "SessionOwner";
    }
}
