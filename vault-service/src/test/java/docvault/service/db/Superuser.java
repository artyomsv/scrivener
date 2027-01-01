package docvault.service.db;

/** Only for the trial. */
public final class Superuser {

    private Superuser() {}

    public static String ask(String sql) throws Exception {
        return TestDatabase.shared().asSuperuser(sql);
    }
}
