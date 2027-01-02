package docvault.service.export;

import docvault.service.accesslog.LockReason;

/** Why a vault was locked, in words. The names are those of the reason. */
enum LockText {
    IDLE("längere Zeit nichts getan", "nothing done for some time"),
    TOTAL("längste Zeit erreicht", "longest time reached"),
    USER_LOCK("von Ihnen gesperrt", "locked by you"),
    UNLOCK_FAILED("Fehler beim Entsperren", "fault during the unlock"),
    USER_LOCK_ALL("von Ihnen überall gesperrt", "locked by you everywhere"),
    USER_ENDED_SESSION("Sitzung von Ihnen beendet", "session ended by you"),
    LOGOUT("Abmeldung", "logout"),
    LOGIN_CHANGED("andere Anmeldung", "another login"),
    METHOD_REMOVED("Schlüssel entfernt", "key removed"),
    ACCOUNT_CLOSING("Konto wird gelöscht", "account is being deleted");

    private final String german;
    private final String english;

    LockText(String german, String english) {
        this.german = german;
        this.english = english;
    }

    /** A test compares the two lists, so a new reason needs its words. */
    static LockText of(LockReason reason) {
        return valueOf(reason.name());
    }

    String german() {
        return german;
    }

    String english() {
        return english;
    }
}
