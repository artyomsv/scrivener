package docvault.service.deletion.dao;

/** Only in a trial: the fault that is in the product now. */
public final class Planted {

    public enum Fault {
        NONE,
        WITHOUT_LOCKED_OUT,
        WITHOUT_KEYS,
        WITHOUT_THE_ENTRY,
        WITHOUT_OBJECTS,
        WITHOUT_ROWS,
        WITHOUT_LOGIN,
        WITHOUT_LISTED,
        NO_START_AFTER_A_STOP,
        A_ROW_OF_THE_OTHER_USER,
        THE_CANCEL_COMES_BACK,
        ONLY_THE_LAST_ENTRY,
        ONE_VERSION_IS_NONE,
        A_COPY_WITH_ANOTHER_NAME,
        A_FILE_OF_THE_OTHER_USER_CHANGED,
        A_FILE_OF_THE_OTHER_USER_LOST,
        SOMEBODY_CATCHES_THE_STOP,
        THE_VAULT_ID_IN_THE_LOG
    }

    private static volatile Fault now = Fault.NONE;
    private static volatile String other = "";
    private static volatile String file = "";

    private Planted() {}

    public static void plant(Fault fault, String otherUser) {
        now = fault;
        other = otherUser;
    }

    /** The object name of a file of the other user. */
    public static void file(String name) {
        file = name;
    }

    public static String file() {
        return file;
    }

    public static boolean is(Fault fault) {
        return now == fault;
    }

    public static String other() {
        return other;
    }
}
