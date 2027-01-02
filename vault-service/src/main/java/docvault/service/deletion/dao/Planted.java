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
        THE_CANCEL_COMES_BACK
    }

    private static volatile Fault now = Fault.NONE;
    private static volatile String other = "";

    private Planted() {}

    public static void plant(Fault fault, String otherUser) {
        now = fault;
        other = otherUser;
    }

    public static boolean is(Fault fault) {
        return now == fault;
    }

    public static String other() {
        return other;
    }
}
